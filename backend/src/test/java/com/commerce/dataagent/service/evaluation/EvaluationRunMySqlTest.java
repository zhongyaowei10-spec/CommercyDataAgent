package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.evaluation.*;
import com.commerce.dataagent.mapper.evaluation.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 真实 MySQL 验证任务领取、有限并发、取消迟到结果、中断恢复、重试与重评分幂等。 */
@SpringBootTest(classes = EvaluationRunMySqlTest.Application.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "COMMERCE_BUSINESS_IT", matches = "true")
@ActiveProfiles("evaluation-run-it")
class EvaluationRunMySqlTest {
    private static final String SCHEMA = "eval_runs_" + UUID.randomUUID().toString().replace("-", "");
    private static final String BASE = "jdbc:mysql://127.0.0.1:"
            + System.getenv().getOrDefault("COMMERCE_BUSINESS_MYSQL_PORT", "13329") + "/";
    private static final Instant AS_OF = Instant.parse("2026-12-12T04:00:00Z");

    @Configuration(proxyBeanMethods = false)
    @Profile("evaluation-run-it")
    @EnableAutoConfiguration
    @MapperScan("com.commerce.dataagent.mapper.evaluation")
    @EnableConfigurationProperties({EvaluationRunProperties.class, EvaluationScoringProperties.class})
    @Import({EvaluationRunService.class, EvaluationRunPersistenceService.class})
    static class Application {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean(name = "evaluationRunExecutor")
        TrackingExecutor evaluationRunExecutor() {
            return new TrackingExecutor();
        }

        @Bean
        EvaluationExecutionService executionService() {
            return mock(EvaluationExecutionService.class);
        }

        @Bean
        RagasClient ragasClient() {
            return mock(RagasClient.class);
        }
    }

    static class TrackingExecutor implements Executor {
        private volatile CountDownLatch done = new CountDownLatch(0);

        void arm() {
            done = new CountDownLatch(1);
        }

        void await() throws InterruptedException {
            assertTrue(done.await(10, TimeUnit.SECONDS));
        }

        @Override
        public void execute(Runnable runnable) {
            CountDownLatch latch = done;
            Thread thread = new Thread(() -> {
                try {
                    runnable.run();
                } finally {
                    latch.countDown();
                }
            }, "evaluation-test-run");
            thread.start();
        }
    }

    @Autowired EvaluationRunService service;
    @Autowired EvaluationRunPersistenceService persistence;
    @Autowired EvaluationExecutionService execution;
    @Autowired RagasClient ragas;
    @Autowired TrackingExecutor executor;
    @Autowired EvaluationRunMapper runs;
    @Autowired EvaluationRunSampleMapper samples;
    @Autowired EvaluationAttemptMapper attempts;
    @Autowired EvaluationScoreMapper scores;
    @Autowired EvaluationRetrievalRecordMapper retrievals;
    @Autowired EvaluationCaseMapper cases;
    @Autowired EvaluationDatasetMapper datasets;
    @Autowired EvaluationDatasetVersionMapper versions;
    @Autowired EvaluationRunProperties runProperties;
    @Autowired EvaluationScoringProperties scoringProperties;
    final JsonMapper json = JsonMapper.builder().build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        try (Connection root = DriverManager.getConnection(BASE, "root", "root-test");
             Statement ddl = root.createStatement()) {
            ddl.execute("CREATE DATABASE " + SCHEMA + " CHARACTER SET utf8mb4");
        }
        registry.add("spring.datasource.url", () -> BASE + SCHEMA + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "root-test");
        registry.add("commerce.evaluation.runs.concurrency", () -> "1");
        registry.add("commerce.evaluation.runs.lease-seconds", () -> "5");
        registry.add("commerce.evaluation.scoring.worker-url", () -> "http://127.0.0.1:9");
        registry.add("commerce.evaluation.scoring.worker-token", () -> "worker-secret-token");
        registry.add("commerce.evaluation.scoring.worker-timeout-seconds", () -> "5");
        registry.add("commerce.evaluation.scoring.judge-model", () -> "deepseek-chat");
    }

    @BeforeEach
    void setUp() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        runProperties.setEnabled(true);
        try (Connection connection = DriverManager.getConnection(
                BASE + SCHEMA + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true", "root", "root-test");
             Statement statement = connection.createStatement()) {
            for (String table : List.of("evaluation_scores", "evaluation_retrieval_records",
                    "evaluation_execution_links", "evaluation_attempts", "evaluation_run_samples",
                    "evaluation_runs", "evaluation_cases", "evaluation_dataset_versions", "evaluation_datasets")) {
                statement.executeUpdate("DELETE FROM " + table);
            }
        }
        reset(execution, ragas);
        doAnswer(invocation -> context(invocation.getArgument(0)))
                .when(execution).prepare(anyLong(), anyString(), anyString(), any(Instant.class), anyInt(), anyString());
        doAnswer(invocation -> {
            long runId = invocation.getArgument(0);
            long sampleId = invocation.getArgument(1);
            long attemptId = invocation.getArgument(2);
            return completeExecution(runId, sampleId, attemptId);
        }).when(execution).executeInternal(anyLong(), anyLong(), anyLong());
        doAnswer(invocation -> {
            ScoreRequest request = invocation.getArgument(0);
            return successScore(request, 0.75);
        }).when(ragas).score(any(ScoreRequest.class), anyString(), anyString());
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @AfterAll
    static void dropSchema() throws Exception {
        assertTrue(SCHEMA.matches("eval_runs_[a-f0-9]{32}"));
        try (Connection root = DriverManager.getConnection(BASE, "root", "root-test");
             Statement ddl = root.createStatement()) {
            ddl.execute("DROP DATABASE IF EXISTS " + SCHEMA);
        }
    }

    private EvaluationRunContext context(long versionId) {
        EvaluationRunContext context = new EvaluationRunContext();
        context.setDatasetVersionId(versionId);
        context.setDatasetHash("a".repeat(64));
        context.setBaselineId("golden-core");
        context.setBaselineHash("b".repeat(64));
        context.setDataHash("c".repeat(64));
        context.setRuleVersion("V1");
        context.setSchemaVersion("S1");
        context.setKnowledgeIndexVersion("V1");
        context.setEmbeddingId("embedding-test");
        context.setEmbeddingDimensions(64);
        context.setModelId("model-test");
        context.setPromptVersion("CHAT-SQL-PROMPT-2");
        context.setJudgeConfigId(scoringProperties.getJudgeConfigId());
        context.setJudgeConfigHash(scoringProperties.judgeConfigHash());
        context.setJudgeEngineVersion(scoringProperties.getJudgeEngineVersion());
        context.setJudgePromptVersion(scoringProperties.getJudgePromptVersion());
        context.setJudgeModel(scoringProperties.getJudgeModel());
        context.setKnowledgeCollection("eval_knowledge");
        context.setSchemaCollection("eval_schema");
        context.setAsOf(AS_OF);
        context.setTimeZone("Asia/Shanghai");
        context.setTopK(5);
        context.setMode("FULL_AGENT");
        return context;
    }

    private long publishedVersion(String prefix, int caseCount) {
        EvaluationDataset dataset = new EvaluationDataset();
        dataset.setName(prefix + "-" + UUID.randomUUID());
        dataset.setCreatedBy("admin");
        datasets.insert(dataset);
        EvaluationDatasetVersion version = new EvaluationDatasetVersion();
        version.setDatasetId(dataset.getId());
        version.setVersionNo(1);
        version.setStatus("PUBLISHED");
        version.setRuleVersion("V1");
        version.setContentHash("d".repeat(64));
        version.setChangeReason("测试标准");
        version.setReviewedBy("admin");
        version.setReviewedAt(AS_OF);
        versions.insert(version);
        for (int index = 0; index < caseCount; index++) {
            EvaluationCase sample = new EvaluationCase();
            sample.setDatasetVersionId(version.getId());
            sample.setCaseKey("case-" + index);
            sample.setQuestion("本周实付金额是多少？");
            sample.setExpectedBehavior("QUERY");
            sample.setSplit("DEVELOPMENT");
            sample.setDefinitionJson("{\"mode\":\"FULL_AGENT\",\"knowledgeVersion\":\"V1\",\"referenceAnswer\":\"REFERENCE_ONLY_SECRET\"}");
            cases.insert(sample);
        }
        return version.getId();
    }

    private EvaluationRunStartRequest request(long versionId) {
        EvaluationRunStartRequest request = new EvaluationRunStartRequest();
        request.setDatasetVersionId(versionId);
        request.setBaselineId("golden-core");
        request.setBaselineHash("b".repeat(64));
        request.setAsOf(AS_OF);
        request.setTopK(5);
        request.setMode("FULL_AGENT");
        return request;
    }

    private EvaluationExecutionResult completeExecution(long runId, long sampleId, long attemptId) throws Exception {
        assertEquals(1, attempts.claim(attemptId, runId, sampleId));
        EvaluationRetrievedHit hit = new EvaluationRetrievedHit();
        hit.setRank(1);
        hit.setEntryId("entry-1");
        hit.setReason("ACCEPTED");
        hit.setKnowledgeType("METRIC_DEFINITION");
        hit.setTitle("退款口径");
        hit.setBody("退款金额以退款成功事件发生时间归属。");
        EvaluationRetrievalTrace trace = new EvaluationRetrievalTrace();
        trace.setDomain("BUSINESS");
        trace.setPhase("INITIAL");
        trace.setSource("FINAL_CONTEXT");
        trace.setQuery("本周实付金额是多少？");
        trace.setRequestedK(5);
        trace.getHits().add(hit);
        EvaluationRetrievalRecord record = new EvaluationRetrievalRecord();
        record.setRunId(runId);
        record.setSampleId(sampleId);
        record.setAttemptId(attemptId);
        record.setSequenceNo(1);
        record.setPhase("INITIAL");
        record.setSource("FINAL_CONTEXT");
        record.setRequestedK(5);
        record.setEvidenceJson(json.writeValueAsString(trace));
        retrievals.insert(record);
        AgentTurnVO answer = new AgentTurnVO();
        answer.setStatus("QUERY");
        answer.setCalculation("按成功支付事件发生时间统计口径。");
        answer.setMessage("查询成功，返回1行。");
        EvaluationExecutionResult result = new EvaluationExecutionResult("FULL_AGENT", answer, 1,
                List.of("executeQuery"), 1, 0, 0);
        assertEquals(1, attempts.finish(attemptId, "COMPLETED", json.writeValueAsString(result), null));
        assertEquals(1, samples.status(sampleId, "COMPLETED"));
        return result;
    }

    private ScoreResponse successScore(ScoreRequest request, double score) {
        List<ScoreResponse.Claim> claims = new ArrayList<>();
        claims.add(new ScoreResponse.Claim("声明一", true));
        claims.add(new ScoreResponse.Claim("声明二", true));
        claims.add(new ScoreResponse.Claim("声明三", true));
        claims.add(new ScoreResponse.Claim("声明四", score < 0.75 ? false : true));
        return new ScoreResponse(1, request.runId(), request.sampleId(), request.attemptId(),
                "faithfulness", "1", scoringProperties.getJudgeEngineVersion(),
                scoringProperties.judgeConfigHash(), "SUCCESS", BigDecimal.valueOf(score), "SCORED", claims);
    }

    @Test
    void createExecutesSequentiallyScoresIdempotentlyAndRescoreReusesEvidence() throws Exception {
        long versionId = publishedVersion("run", 1);
        EvaluationRunVO created = service.create(request(versionId));
        assertEquals("QUEUED", created.getStatus());
        assertEquals(1, created.getProgress().getPendingSamples());
        assertEquals(1, created.getProgress().getTotalSamples());
        assertNotNull(created.getCreatedAt());
        assertEquals(scoringProperties.judgeConfigHash(), created.getJudgeConfigHash());
        EvaluationRun stored = runs.findById(created.getId());
        assertEquals("QUEUED", stored.getStatus());
        assertFalse(stored.getConfigJson().contains("worker-secret-token"));

        executor.arm();
        service.processNext();
        service.processNext();
        executor.await();
        EvaluationRunVO completed = service.read(created.getId());
        assertEquals("COMPLETED", completed.getStatus());
        assertEquals(1, completed.getProgress().getCompletedSamples());
        assertEquals(1, completed.getProgress().getScoreSuccess());
        assertEquals(0, completed.getProgress().getScoreError());
        assertEquals(0, new BigDecimal("1.0000").compareTo(completed.getProgress().getCompletedRatio()));
        List<EvaluationAttempt> attemptRows = attempts.listForRun(created.getId());
        assertEquals(2, attemptRows.size());
        EvaluationAttempt executed = attemptRows.stream().filter(a -> "EXECUTION".equals(a.getKind())).findFirst().orElseThrow();
        EvaluationAttempt scored = attemptRows.stream().filter(a -> "SCORING".equals(a.getKind())).findFirst().orElseThrow();
        assertEquals("COMPLETED", executed.getStatus());
        assertEquals("COMPLETED", scored.getStatus());
        List<EvaluationScore> scoreRows = scores.forAttempt(scored.getId());
        assertEquals(1, scoreRows.size());
        assertEquals("SUCCESS", scoreRows.getFirst().getStatus());
        assertEquals(0, new BigDecimal("0.75").compareTo(scoreRows.getFirst().getScore()));
        String details = scoreRows.getFirst().getDetailsJson();
        assertTrue(details.contains("声明一"));
        assertTrue(details.contains("ragas-0.4.4"));
        assertTrue(details.contains(scoringProperties.judgeConfigHash()));
        assertFalse(details.contains("worker-secret-token"));
        org.mockito.ArgumentCaptor<ScoreRequest> requestCaptor = org.mockito.ArgumentCaptor.forClass(ScoreRequest.class);
        verify(ragas, times(1)).score(requestCaptor.capture(), eq(scoringProperties.judgeConfigHash()), eq("ragas-0.4.4"));
        ScoreRequest sent = requestCaptor.getValue();
        assertEquals("本周实付金额是多少？", sent.question());
        assertEquals("按成功支付事件发生时间统计口径。", sent.response());
        assertTrue(sent.retrievedContexts().contains("退款金额以退款成功事件发生时间归属。"));
        assertEquals(scoringProperties.getJudgeConfigId(), sent.judgeConfigId());
        assertFalse(json.writeValueAsString(sent).contains("REFERENCE_ONLY_SECRET"));
        assertFalse(json.writeValueAsString(sent).contains("worker-secret-token"));
        verify(execution, times(1)).executeInternal(anyLong(), anyLong(), anyLong());

        // 重复写入同一评分尝试不会产生第二条成绩，也不改写已完成记录。
        boolean duplicate = persistence.storeScoringResult(created.getId(), scored.getSampleId(), scored.getId(),
                null, false, "SUCCESS", "COMPLETED", "SCORED", new BigDecimal("0.75"), "{}", "{}");
        assertFalse(duplicate);
        assertEquals(1, scores.forAttempt(scored.getId()).size());

        // 重评分创建新的评分尝试并复用执行快照，不重新运行 Agent。
        service.rescore(created.getId());
        verify(execution, times(1)).executeInternal(anyLong(), anyLong(), anyLong());
        verify(ragas, times(2)).score(any(), anyString(), anyString());
        List<EvaluationAttempt> afterRescore = this.attempts.listForRun(created.getId());
        assertEquals(1, afterRescore.stream().filter(a -> "EXECUTION".equals(a.getKind())).count());
        List<EvaluationAttempt> scoringAttempts = afterRescore.stream()
                .filter(a -> "SCORING".equals(a.getKind())).sorted(Comparator.comparing(EvaluationAttempt::getAttemptNo)).toList();
        assertEquals(2, scoringAttempts.size());
        assertEquals(1, scoringAttempts.getFirst().getAttemptNo());
        assertEquals(2, scoringAttempts.getLast().getAttemptNo());
        assertEquals(1, scores.forAttempt(scoringAttempts.getFirst().getId()).size());
        assertEquals(1, scores.forAttempt(scoringAttempts.getLast().getId()).size());
        assertEquals(1, service.read(created.getId()).getProgress().getScoreSuccess());
        service.processNext();
        assertEquals("COMPLETED", runs.findById(created.getId()).getStatus());
    }

    @Test
    void duplicateClaimHasSingleWinnerAndConcurrencyDefaultsToOne() throws Exception {
        long versionId = publishedVersion("concurrent", 1);
        long first = service.create(request(versionId)).getId();
        long second = service.create(request(versionId)).getId();
        CountDownLatch gate = new CountDownLatch(1);
        CountDownLatch entered = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            try {
                gate.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return completeExecution(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
        }).when(execution).executeInternal(anyLong(), anyLong(), anyLong());
        executor.arm();
        service.processNext();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        service.processNext();
        assertEquals("RUNNING", runs.findById(first).getStatus());
        assertEquals("QUEUED", runs.findById(second).getStatus());
        gate.countDown();
        executor.await();
        assertEquals("COMPLETED", runs.findById(first).getStatus());

        // 直接并发条件更新只有一方能领取同一 QUEUED 任务。
        long third = service.create(request(versionId)).getId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger winners = new AtomicInteger();
            List<Future<Integer>> futures = new ArrayList<>();
            for (String token : List.of("instance-a:t1", "instance-b:t2")) {
                futures.add(pool.submit(() -> {
                    start.await();
                    int result = runs.claim(third, token, Instant.now().plusSeconds(60));
                    if (result == 1) {
                        winners.incrementAndGet();
                    }
                    return result;
                }));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
            assertEquals(1, winners.get());
            assertEquals("RUNNING", runs.findById(third).getStatus());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cancelDuringInFlightScoringKeepsCancelledStateAndCompletedScores() throws Exception {
        long versionId = publishedVersion("cancel", 2);
        long runId = service.create(request(versionId)).getId();
        List<EvaluationRunSample> rows = samples.list(runId);
        long secondSampleId = rows.get(1).getId();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            ScoreRequest request = invocation.getArgument(0);
            if (String.valueOf(secondSampleId).equals(request.sampleId())) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            return successScore(request, 0.75);
        }).when(ragas).score(any(ScoreRequest.class), anyString(), anyString());
        executor.arm();
        service.processNext();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        EvaluationRunVO cancelled = service.cancel(runId);
        assertEquals("CANCELLED", cancelled.getStatus());
        assertEquals(1, cancelled.getProgress().getCompletedSamples());
        assertEquals(1, cancelled.getProgress().getCancelledSamples());
        assertEquals("CANCELLED", samples.findById(secondSampleId).getStatus());
        EvaluationAttempt secondScoring = attempts.latest(runId, secondSampleId, "SCORING");
        assertEquals("CANCELLED", secondScoring.getStatus());
        assertEquals("RUN_CANCELLED", secondScoring.getErrorCode());
        release.countDown();
        executor.await();
        EvaluationRunVO afterLateResponse = service.read(runId);
        assertEquals("CANCELLED", afterLateResponse.getStatus());
        assertEquals("CANCELLED", runs.findById(runId).getStatus());
        assertEquals(1, afterLateResponse.getProgress().getCompletedSamples());
        assertEquals(1, afterLateResponse.getProgress().getCancelledSamples());
        assertEquals("CANCELLED", samples.findById(secondSampleId).getStatus());
        assertEquals("CANCELLED", attempts.findById(secondScoring.getId()).getStatus());
        assertEquals(0, scores.forAttempt(secondScoring.getId()).size());
        EvaluationAttempt firstScoring = attempts.latest(runId, rows.getFirst().getId(), "SCORING");
        assertEquals(1, scores.forAttempt(firstScoring.getId()).size());
    }

    @Test
    void interruptedRunIsMarkedAndExplicitRetryPreservesOldAttempts() throws Exception {
        long versionId = publishedVersion("interrupt", 2);
        long runId = service.create(request(versionId)).getId();
        List<EvaluationRunSample> rows = samples.list(runId);
        long keptSampleId = rows.getFirst().getId();
        long interruptedSampleId = rows.get(1).getId();
        // 构造旧实例遗留: 样本一已完成并有成绩，样本二停在运行中尝试，租约已过期。
        completeExecution(runId, keptSampleId, insertAttempt(runId, keptSampleId, "EXECUTION", 1, "PENDING"));
        long keptScoringId = insertAttempt(runId, keptSampleId, "SCORING", 1, "RUNNING");
        EvaluationScore keptScore = new EvaluationScore();
        keptScore.setRunId(runId);
        keptScore.setSampleId(keptSampleId);
        keptScore.setAttemptId(keptScoringId);
        keptScore.setMetricId("faithfulness");
        keptScore.setMetricVersion("1");
        keptScore.setStatus("SUCCESS");
        keptScore.setScore(new BigDecimal("0.75"));
        keptScore.setReason("SCORED");
        keptScore.setDetailsJson("{}");
        scores.insert(keptScore);
        attempts.finish(keptScoringId, "COMPLETED", "{}", null);
        long oldAttempt = insertAttempt(runId, interruptedSampleId, "EXECUTION", 1, "RUNNING");
        try (Connection connection = DriverManager.getConnection(
                BASE + SCHEMA + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true", "root", "root-test");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE evaluation_runs SET status='RUNNING', claim_token='old-instance:dead', "
                    + "lease_until=DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 MINUTE) WHERE id=" + runId);
            statement.executeUpdate("UPDATE evaluation_run_samples SET status='RUNNING' WHERE id=" + interruptedSampleId);
        }
        assertEquals(1, service.interruptStale(Instant.now(), true));
        EvaluationRun interrupted = runs.findById(runId);
        assertEquals("INTERRUPTED", interrupted.getStatus());
        assertEquals("INCOMPLETE", interrupted.getQualityStatus());
        assertNull(interrupted.getClaimToken());
        assertEquals("COMPLETED", samples.findById(keptSampleId).getStatus());
        assertEquals("INTERRUPTED", samples.findById(interruptedSampleId).getStatus());
        assertEquals("INTERRUPTED", attempts.findById(oldAttempt).getStatus());
        assertEquals("SERVICE_INTERRUPTED", attempts.findById(oldAttempt).getErrorCode());
        assertEquals(1, scores.forAttempt(keptScoringId).size());

        EvaluationRunVO retried = service.retry(runId);
        assertEquals("QUEUED", retried.getStatus());
        assertEquals(1, retried.getProgress().getCompletedSamples());
        assertEquals(1, retried.getProgress().getPendingSamples());
        assertEquals("COMPLETED", samples.findById(keptSampleId).getStatus());
        assertEquals("PENDING", samples.findById(interruptedSampleId).getStatus());
        assertEquals("INTERRUPTED", attempts.findById(oldAttempt).getStatus());

        reset(execution, ragas);
        doAnswer(invocation -> completeExecution(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)))
                .when(execution).executeInternal(anyLong(), anyLong(), anyLong());
        doAnswer(invocation -> successScore(invocation.getArgument(0), 0.75))
                .when(ragas).score(any(ScoreRequest.class), anyString(), anyString());
        executor.arm();
        service.processNext();
        executor.await();
        assertEquals("COMPLETED", runs.findById(runId).getStatus());
        verify(execution, times(1)).executeInternal(eq(runId), eq(interruptedSampleId), anyLong());
        List<EvaluationAttempt> executionAttempts = attempts.listForRun(runId).stream()
                .filter(a -> "EXECUTION".equals(a.getKind()) && a.getSampleId().longValue() == interruptedSampleId).toList();
        assertEquals(2, executionAttempts.size());
        assertTrue(executionAttempts.stream().anyMatch(a -> a.getAttemptNo() == 1 && "INTERRUPTED".equals(a.getStatus())));
        assertTrue(executionAttempts.stream().anyMatch(a -> a.getAttemptNo() == 2 && "COMPLETED".equals(a.getStatus())));
        assertEquals(1, scores.forAttempt(keptScoringId).size());

        // 已全部完成的任务不能无意义重试，重评分仍可复用证据。
        assertThrows(com.commerce.dataagent.exception.EvaluationFailure.class, () -> service.retry(runId));
        service.rescore(runId);
        verify(execution, times(1)).executeInternal(anyLong(), anyLong(), anyLong());
    }

    @Test
    void workerUnavailableMarksScoringErrorWithoutFakeScore() throws Exception {
        long versionId = publishedVersion("worker-off", 1);
        long runId = service.create(request(versionId)).getId();
        doThrow(new RagasClientException("JUDGE_UNAVAILABLE"))
                .when(ragas).score(any(ScoreRequest.class), anyString(), anyString());
        executor.arm();
        service.processNext();
        executor.await();
        EvaluationRunVO view = service.read(runId);
        assertEquals("COMPLETED", view.getStatus());
        assertEquals("INCOMPLETE", view.getQualityStatus());
        assertEquals(1, view.getProgress().getCompletedSamples());
        assertEquals(0, view.getProgress().getScoreSuccess());
        assertEquals(1, view.getProgress().getScoreError());
        EvaluationAttempt scoring = attempts.latest(runId, samples.list(runId).getFirst().getId(), "SCORING");
        assertEquals("ERROR", scoring.getStatus());
        assertEquals("JUDGE_UNAVAILABLE", scoring.getErrorCode());
        List<EvaluationScore> rows = scores.forAttempt(scoring.getId());
        assertEquals(1, rows.size());
        assertEquals("ERROR", rows.getFirst().getStatus());
        assertEquals("JUDGE_UNAVAILABLE", rows.getFirst().getReason());
        assertNull(rows.getFirst().getScore());
        tools.jackson.databind.JsonNode details = json.readTree(rows.getFirst().getDetailsJson());
        assertEquals(0, details.get("claims").size());
        assertFalse(rows.getFirst().getDetailsJson().contains("worker-secret-token"));
    }

    @Test
    void explainScoresUsingMergedContextAndTaskConditionsWithoutFinalContext() throws Exception {
        long versionId = publishedVersion("explain", 1);
        long runId = service.create(request(versionId)).getId();
        doAnswer(invocation -> {
            long run = invocation.getArgument(0);
            long sample = invocation.getArgument(1);
            long attempt = invocation.getArgument(2);
            assertEquals(1, attempts.claim(attempt, run, sample));
            EvaluationRetrievedHit hit = new EvaluationRetrievedHit();
            hit.setRank(1);
            hit.setEntryId("entry-refund");
            hit.setReason("ACCEPTED");
            hit.setKnowledgeType("METRIC_DEFINITION");
            hit.setTitle("退款金额");
            hit.setBody("退款金额按退款成功事件发生时间归属。");
            EvaluationRetrievalTrace trace = new EvaluationRetrievalTrace();
            trace.setDomain("BUSINESS");
            trace.setPhase("INITIAL");
            trace.setSource("MERGED");
            trace.setRequestedK(5);
            trace.getHits().add(hit);
            EvaluationRetrievalRecord record = new EvaluationRetrievalRecord();
            record.setRunId(run);
            record.setSampleId(sample);
            record.setAttemptId(attempt);
            record.setSequenceNo(1);
            record.setPhase("INITIAL");
            record.setSource("MERGED");
            record.setRequestedK(5);
            record.setEvidenceJson(json.writeValueAsString(trace));
            retrievals.insert(record);
            AgentTurnVO answer = new AgentTurnVO();
            answer.setStatus("EXPLAIN");
            answer.setMessage("退款金额按退款成功事件发生时间归属，区间按北京时间。");
            answer.setDurationMs(11L);
            com.commerce.dataagent.domain.vo.agent.AgentConditionsVO conditions =
                    new com.commerce.dataagent.domain.vo.agent.AgentConditionsVO();
            conditions.setMetric("refundAmount");
            conditions.setRangeStart(Instant.parse("2026-11-30T16:00:00Z"));
            conditions.setRangeEnd(AS_OF);
            answer.setConditions(conditions);
            EvaluationExecutionResult result = new EvaluationExecutionResult("FULL_AGENT", answer, 1,
                    List.of("composeAnswer"), 1, 0, 0);
            assertEquals(1, attempts.finish(attempt, "COMPLETED", json.writeValueAsString(result), null));
            assertEquals(1, samples.status(sample, "COMPLETED"));
            return result;
        }).when(execution).executeInternal(anyLong(), anyLong(), anyLong());
        org.mockito.ArgumentCaptor<ScoreRequest> captor = org.mockito.ArgumentCaptor.forClass(ScoreRequest.class);
        doAnswer(invocation -> successScore(invocation.getArgument(0), 0.75)).when(ragas)
                .score(captor.capture(), anyString(), anyString());
        executor.arm();
        service.processNext();
        executor.await();
        ScoreRequest sent = captor.getValue();
        assertEquals("退款金额按退款成功事件发生时间归属，区间按北京时间。", sent.response());
        assertTrue(sent.retrievedContexts().stream().anyMatch(value -> value.contains("任务条件")));
        assertTrue(sent.retrievedContexts().contains("退款金额按退款成功事件发生时间归属。"));
        assertEquals("COMPLETED", service.read(runId).getStatus(), "任务应完成");
        EvaluationRunSample sample = samples.list(runId).getFirst();
        EvaluationAttempt scoring = attempts.latest(runId, sample.getId(), "SCORING");
        assertEquals("COMPLETED", scoring.getStatus());
        assertEquals(1, scores.forAttempt(scoring.getId()).size());
        assertEquals("SUCCESS", scores.forAttempt(scoring.getId()).getFirst().getStatus());
    }

    @Test
    void disabledEntryBlocksNewMutationButKeepsExistingRecordsReadable() throws Exception {
        long versionId = publishedVersion("disabled", 1);
        EvaluationRunVO existing = service.create(request(versionId));
        runProperties.setEnabled(false);
        try {
            assertThrows(AnalyticsFailure.class, () -> service.create(request(versionId)));
            assertThrows(AnalyticsFailure.class, () -> service.retry(existing.getId()));
            assertThrows(AnalyticsFailure.class, () -> service.rescore(existing.getId()));
            service.processNext();
            assertEquals("QUEUED", runs.findById(existing.getId()).getStatus());
            assertEquals(existing.getId(), service.read(existing.getId()).getId());
            assertFalse(service.list(20, 0).isEmpty());
        } finally {
            runProperties.setEnabled(true);
        }
    }

    private long insertAttempt(long runId, long sampleId, String kind, int attemptNo, String status) {
        EvaluationAttempt attempt = new EvaluationAttempt();
        attempt.setRunId(runId);
        attempt.setSampleId(sampleId);
        attempt.setKind(kind);
        attempt.setAttemptNo(attemptNo);
        attempt.setStatus(status);
        attempt.setSnapshotJson("{}");
        attempts.insert(attempt);
        return attempt.getId();
    }
}
