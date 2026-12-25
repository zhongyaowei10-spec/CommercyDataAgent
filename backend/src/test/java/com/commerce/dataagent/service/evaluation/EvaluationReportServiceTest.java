package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.mapper.evaluation.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EvaluationReportServiceTest {
    private final EvaluationRunService runService = mock(EvaluationRunService.class);
    private final EvaluationRunMapper runs = mock(EvaluationRunMapper.class);
    private final EvaluationDatasetVersionMapper versions = mock(EvaluationDatasetVersionMapper.class);
    private final EvaluationDatasetMapper datasets = mock(EvaluationDatasetMapper.class);
    private final EvaluationRunSampleMapper samples = mock(EvaluationRunSampleMapper.class);
    private final EvaluationCaseMapper cases = mock(EvaluationCaseMapper.class);
    private final EvaluationAttemptMapper attempts = mock(EvaluationAttemptMapper.class);
    private final EvaluationScoreMapper scores = mock(EvaluationScoreMapper.class);
    private final EvaluationRetrievalRecordMapper retrievals = mock(EvaluationRetrievalRecordMapper.class);
    private final EvaluationExecutionLinkMapper links = mock(EvaluationExecutionLinkMapper.class);
    private final EvaluationReferenceService references = mock(EvaluationReferenceService.class);
    private final EvaluationBaselineRegistryService registry = mock(EvaluationBaselineRegistryService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-18T04:00:00Z"), ZoneOffset.UTC);
    private final JsonMapper json = JsonMapper.builder().build();
    private final EvaluationReportService service = new EvaluationReportService(runService, runs, versions,
            datasets, samples, cases, attempts, scores, retrievals, links, references, registry, clock);
    private final Map<Long, EvaluationRun> runRows = new HashMap<>();
    private final Map<Long, EvaluationRunVO> runViews = new HashMap<>();
    private final Map<Long, EvaluationDatasetVersion> versionRows = new HashMap<>();
    private final Map<Long, EvaluationDataset> datasetRows = new HashMap<>();
    private final Map<Long, List<EvaluationRunSample>> sampleRows = new HashMap<>();
    private final Map<Long, EvaluationCase> caseRows = new HashMap<>();
    private final Map<Long, List<EvaluationAttempt>> attemptRows = new HashMap<>();
    private final Map<Long, List<EvaluationScore>> scoreRows = new HashMap<>();
    private final Map<Long, List<EvaluationRetrievalRecord>> retrievalRows = new HashMap<>();
    private final Map<Long, Map<String, Object>> linkRows = new HashMap<>();
    private final Map<Long, EvaluationReferenceResult> referenceFailures = new HashMap<>();
    private final Map<String, List<Map<String, Object>>> auditRows = new HashMap<>();
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(runs.findById(anyLong())).thenAnswer(invocation -> runRows.get(invocation.getArgument(0)));
        when(runService.read(anyLong())).thenAnswer(invocation -> runViews.get(invocation.getArgument(0)));
        when(versions.findById(anyLong())).thenAnswer(invocation -> versionRows.get(invocation.getArgument(0)));
        when(datasets.findById(anyLong())).thenAnswer(invocation -> datasetRows.get(invocation.getArgument(0)));
        when(samples.list(anyLong())).thenAnswer(invocation -> sampleRows.getOrDefault(invocation.getArgument(0), List.of()));
        when(cases.findById(anyLong())).thenAnswer(invocation -> caseRows.get(invocation.getArgument(0)));
        when(attempts.listForRun(anyLong())).thenAnswer(invocation -> attemptRows.getOrDefault(invocation.getArgument(0), List.of()));
        when(scores.forRun(anyLong())).thenAnswer(invocation -> scoreRows.getOrDefault(invocation.getArgument(0), List.of()));
        when(retrievals.forAttempt(anyLong())).thenAnswer(invocation -> retrievalRows.getOrDefault(invocation.getArgument(0), List.of()));
        when(links.find(anyLong())).thenAnswer(invocation -> linkRows.get(invocation.getArgument(0)));
        when(registry.runtime(anyString())).thenReturn(mock(EvaluationRuntimeService.class));
        doAnswer(invocation -> referenceResult(invocation.getArgument(1)))
                .when(references).execute(any(EvaluationRunContext.class), any(EvaluationCase.class));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private EvaluationReferenceResult referenceResult(EvaluationCase definition) throws Exception {
        if (referenceFailures.containsKey(definition.getId())) {
            return referenceFailures.get(definition.getId());
        }
        JsonNode definitionJson = json.readTree(definition.getDefinitionJson());
        JsonNode reference = definitionJson.get("reference");
        if (reference == null) {
            return EvaluationReferenceResult.failure("REFERENCE_INVALID");
        }
        EvaluationReferenceContract contract = EvaluationReferenceContract.from(reference);
        return EvaluationReferenceResult.success(contract.getColumns(), contract.getRows());
    }

    private long addStandard(long datasetId, long versionId, String datasetName, String ruleVersion, String reviewedBy) {
        EvaluationDataset dataset = new EvaluationDataset();
        dataset.setId(datasetId);
        dataset.setName(datasetName);
        dataset.setCreatedBy("admin");
        datasetRows.put(datasetId, dataset);
        EvaluationDatasetVersion version = new EvaluationDatasetVersion();
        version.setId(versionId);
        version.setDatasetId(datasetId);
        version.setVersionNo(versionId == 10L ? 1 : 2);
        version.setStatus("PUBLISHED");
        version.setRuleVersion(ruleVersion);
        version.setContentHash("h".repeat(64));
        version.setChangeReason(versionId == 10L ? "旧口径审核" : "新口径待并排查看");
        version.setReviewedBy(reviewedBy);
        version.setReviewedAt(Instant.parse("2026-12-17T04:00:00Z"));
        versionRows.put(versionId, version);
        return versionId;
    }

    private EvaluationRunContext context(long versionId, String ruleVersion, String modelId, String embeddingId,
            String judgeHash, int topK) {
        EvaluationRunContext context = new EvaluationRunContext();
        context.setDatasetVersionId(versionId);
        context.setDatasetHash("a".repeat(64));
        context.setBaselineId("baseline");
        context.setBaselineHash("b".repeat(64));
        context.setDataHash("c".repeat(64));
        context.setRuleVersion(ruleVersion);
        context.setSchemaVersion("S1");
        context.setKnowledgeIndexVersion("K1");
        context.setEmbeddingId(embeddingId);
        context.setEmbeddingDimensions(8);
        context.setModelId(modelId);
        context.setPromptVersion("CHAT-SQL-PROMPT-2");
        context.setJudgeConfigId("judge-local-v1");
        context.setJudgeConfigHash(judgeHash);
        context.setJudgeEngineVersion("ragas-0.4.4");
        context.setJudgePromptVersion("faithfulness-zh-v1");
        context.setJudgeModel("deepseek-chat");
        context.setKnowledgeSpaceId("knowledge");
        context.setSchemaSpaceId("schema");
        context.setAsOf(Instant.parse("2026-12-12T04:00:00Z"));
        context.setTimeZone("Asia/Shanghai");
        context.setTopK(topK);
        context.setMode("FULL_AGENT");
        com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.identity(context);
        return context;
    }

    private long addRun(long versionId, EvaluationRunContext context) {
        long id = nextId++;
        EvaluationRun run = new EvaluationRun();
        run.setId(id);
        run.setDatasetVersionId(versionId);
        run.setMode(context.getMode());
        run.setStatus("COMPLETED");
        run.setQualityStatus("INCOMPLETE");
        run.setBaselineId(context.getBaselineId());
        run.setBaselineHash(context.getBaselineHash());
        run.setAsOf(context.getAsOf());
        run.setConfigJson(json.writeValueAsString(context));
        run.setRequestedBy("admin");
        run.setCreatedAt(Instant.parse("2026-12-17T04:00:00Z"));
        runRows.put(id, run);
        EvaluationRunVO view = new EvaluationRunVO();
        view.setId(id);
        view.setDatasetVersionId(versionId);
        view.setMode(context.getMode());
        view.setStatus("COMPLETED");
        view.setQualityStatus("INCOMPLETE");
        view.setRuleVersion(context.getRuleVersion());
        view.setTopK(context.getTopK());
        view.setModelId(context.getModelId());
        view.setJudgeConfigHash(context.getJudgeConfigHash());
        runViews.put(id, view);
        return id;
    }

    private long addSample(long runId, String caseKey, String expectedBehavior, String definitionJson) {
        long caseId = nextId++;
        EvaluationCase definition = new EvaluationCase();
        definition.setId(caseId);
        definition.setDatasetVersionId(runRows.get(runId).getDatasetVersionId());
        definition.setCaseKey(caseKey);
        definition.setQuestion("问题-" + caseKey);
        definition.setExpectedBehavior(expectedBehavior);
        definition.setSplit("DEVELOPMENT");
        definition.setDefinitionJson(definitionJson);
        caseRows.put(caseId, definition);
        long sampleId = nextId++;
        EvaluationRunSample sample = new EvaluationRunSample();
        sample.setId(sampleId);
        sample.setRunId(runId);
        sample.setDatasetVersionId(runRows.get(runId).getDatasetVersionId());
        sample.setCaseId(caseId);
        sample.setStatus("COMPLETED");
        sampleRows.computeIfAbsent(runId, ignored -> new ArrayList<>()).add(sample);
        return sampleId;
    }

    private EvaluationAttempt addAttempt(long runId, long sampleId, String kind, int attemptNo, String status) {
        long id = nextId++;
        EvaluationAttempt attempt = new EvaluationAttempt();
        attempt.setId(id);
        attempt.setRunId(runId);
        attempt.setSampleId(sampleId);
        attempt.setKind(kind);
        attempt.setAttemptNo(attemptNo);
        attempt.setStatus(status);
        attempt.setSnapshotJson("{}");
        attempt.setCreatedAt(Instant.parse("2026-12-17T04:00:00Z"));
        attemptRows.computeIfAbsent(runId, ignored -> new ArrayList<>()).add(attempt);
        return attempt;
    }

    private void completeExecution(EvaluationAttempt attempt, AgentTurnVO answer) {
        EvaluationExecutionResult result = new EvaluationExecutionResult("FULL_AGENT", answer, 0,
                List.of("executeQuery"), 1, 0, 0);
        attempt.setStatus("COMPLETED");
        attempt.setSnapshotJson(json.writeValueAsString(result));
    }

    private void addScore(long runId, long sampleId, EvaluationAttempt attempt, String status,
            BigDecimal score, String reason, String details) {
        EvaluationScore row = new EvaluationScore();
        row.setId(nextId++);
        row.setRunId(runId);
        row.setSampleId(sampleId);
        row.setAttemptId(attempt.getId());
        row.setMetricId("faithfulness");
        row.setMetricVersion("1");
        row.setStatus(status);
        row.setScore(score);
        row.setReason(reason);
        row.setDetailsJson(details);
        row.setCreatedAt(Instant.parse("2026-12-17T04:00:00Z"));
        scoreRows.computeIfAbsent(runId, ignored -> new ArrayList<>()).add(row);
    }

    private void addRetrieval(EvaluationAttempt attempt, EvaluationRetrievalTrace trace) {
        EvaluationRetrievalRecord record = new EvaluationRetrievalRecord();
        record.setId(nextId++);
        record.setRunId(attempt.getRunId());
        record.setSampleId(attempt.getSampleId());
        record.setAttemptId(attempt.getId());
        record.setSequenceNo(1);
        record.setPhase(trace.getPhase());
        record.setSource(trace.getSource());
        record.setRequestedK(trace.getRequestedK());
        record.setEvidenceJson(json.writeValueAsString(trace));
        retrievalRows.computeIfAbsent(attempt.getId(), ignored -> new ArrayList<>()).add(record);
    }

    private AgentTurnVO queryAnswer(Object amount) {
        AgentTurnVO answer = new AgentTurnVO();
        answer.setStatus("QUERY");
        answer.setMessage("查询成功，返回1行。");
        answer.setCalculation("按成功事件发生时间统计口径。");
        answer.setDurationMs(37L);
        answer.setSql("SELECT SUM(amount) AS value FROM order_events WHERE event_type = ?");
        answer.setSqlParameters(new ArrayList<>(List.of("PAYMENT")));
        answer.setSqlResult(new com.commerce.dataagent.domain.dto.sql.SqlResult(
                List.of(new com.commerce.dataagent.domain.dto.sql.SqlColumn("value", "NEWDECIMAL", "CNY")),
                List.of(List.of(new BigDecimal(String.valueOf(amount)))), false,
                Instant.parse("2026-12-17T04:00:00Z"), 5));
        return answer;
    }

    private String queryDefinition() {
        return """
                {"mode":"FULL_AGENT","knowledgeVersion":"V1","schemaVersion":"S1",
                 "referenceAnswer":"口径答案","relevantKnowledgeGroups":[["A"],["B"],["C"]],
                 "requiredKnowledgeGroups":[["C"]],
                 "reference":{"sql":"SELECT SUM(amount) AS value FROM order_events WHERE event_type = ?",
                   "parameters":[{"type":"STRING","value":"PAYMENT"}],
                   "columns":[{"name":"value","type":"NEWDECIMAL","unit":"CNY"}],
                   "rows":[["1095.00"]],"ordered":false,"scale":2,"roundingMode":"HALF_UP"}}
                """;
    }

    private ObjectNode queryNode() throws Exception {
        return (ObjectNode) json.readTree(queryDefinition());
    }

    private void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @Test
    void reportsEightOfTenExecutionSuccessAndSevenOfTenResultAccuracyWithFixedDenominator() throws Exception {
        addStandard(1, 10, "黄金评测集", "V1", "reviewer-a");
        EvaluationRunContext context = context(10, "V1", "model-a", "embed-a", "d".repeat(64), 5);
        long runId = addRun(10, context);
        for (int index = 0; index < 10; index++) {
            long sampleId = addSample(runId, "q" + index, "QUERY", queryDefinition());
            EvaluationAttempt execution = addAttempt(runId, sampleId, "EXECUTION", 1, "RUNNING");
            EvaluationAttempt scoring = addAttempt(runId, sampleId, "SCORING", 1, "COMPLETED");
            if (index < 8) {
                Object amount = index < 7 ? "1095.00" : "1094.00";
                completeExecution(execution, queryAnswer(amount));
                addScore(runId, sampleId, scoring, "SUCCESS", new BigDecimal("0.75"), "SCORED",
                        "{\"engineVersion\":\"ragas-0.4.4\",\"judgeConfigHash\":\"" + "d".repeat(64)
                                + "\",\"claims\":[{\"statement\":\"声明一\",\"supported\":true},{\"statement\":\"声明二\",\"supported\":true},{\"statement\":\"声明三\",\"supported\":true},{\"statement\":\"声明四\",\"supported\":false}]}");
            } else {
                execution.setStatus("ERROR");
                execution.setErrorCode("EXECUTION_FAILED");
                sampleRows.get(runId).get(index).setStatus("ERROR");
                scoring.setStatus("COMPLETED");
                addScore(runId, sampleId, scoring, "NOT_APPLICABLE", null, "NO_RESPONSE", "{\"claims\":[]}");
            }
        }
        EvaluationReportVO report = service.report(runId);
        assertEquals(runId, report.getRun().getId());
        assertEquals("reviewer-a", report.getStandard().getReviewedBy());
        assertEquals("旧口径审核", report.getStandard().getChangeReason());
        assertNotNull(report.getGeneratedAt());
        assertTrue(report.getFormula().contains("Recall@K"));
        assertTrue(report.getFormula().contains("Precision@K"));
        assertTrue(report.getFormula().contains("MRR@K"));
        assertTrue(report.getFormula().contains("必需知识齐全率"));
        assertEquals(10, report.getBusiness().getQueryExpectedCount());
        assertEquals(8, report.getBusiness().getExecutionSuccessCount());
        assertDecimal("0.8", report.getBusiness().getExecutionSuccessRate());
        assertEquals(7, report.getBusiness().getResultMatchedCount());
        assertDecimal("0.7", report.getBusiness().getResultAccuracyRate());
        assertEquals("FAIL", report.getQualityStatus());
        assertEquals("FAIL", report.getRun().getQualityStatus());
        assertEquals(8, report.getFaithfulness().getScoredSamples());
        assertEquals(2, report.getFaithfulness().getNotApplicableSamples());
        assertDecimal("0.75", report.getFaithfulness().getAverageScore());
        assertDecimal("1", report.getFaithfulness().getCompletionRate());

        EvaluationSampleReportVO correct = report.getSamples().get(0);
        assertEquals("口径答案", correct.getReferenceAnswer());
        assertNotNull(correct.getReference());
        assertNotNull(correct.getSqlResult());
        assertEquals("SUCCESS", correct.getScoringStatus());
        assertEquals(2, correct.getAttempts().size());
        EvaluationAttemptVO scoringAttempt = correct.getAttempts().stream()
                .filter(item -> "SCORING".equals(item.getKind())).findFirst().orElseThrow();
        assertEquals(1, scoringAttempt.getScores().size());
        assertEquals("声明一", scoringAttempt.getScores().getFirst().getDetails().at("/claims/0/statement").asText());
        assertFalse(correct.getScoringError());
        assertEquals(37L, correct.getDurationMs());
        assertTrue(correct.getComparison().getResultMatch());
        assertTrue(correct.getComparison().getConditionsMatch());
        assertTrue(correct.getActualRoute().equals("QUERY"));
        assertTrue(correct.getExecutionSucceeded());

        EvaluationSampleReportVO wrongAmount = report.getSamples().get(7);
        assertFalse(wrongAmount.getComparison().getResultMatch());
        assertFalse(wrongAmount.getComparison().getDifferences().isEmpty());
        assertDecimal("-1.00", wrongAmount.getComparison().getDifferences().getFirst().getDifference());

        EvaluationSampleReportVO failed = report.getSamples().get(9);
        assertEquals("ERROR", failed.getSampleStatus());
        assertFalse(failed.getExecutionSucceeded());
        assertEquals("ERROR", failed.getActualRoute());
        assertFalse(failed.getQueryExecuted());
        assertFalse(failed.getComparison().getResultMatch());
    }

    @Test
    void separatesRagSourcesAndShowsFormulaDenominatorsAndApplicability() throws Exception {
        addStandard(1, 10, "黄金评测集", "V1", "reviewer-a");
        EvaluationRunContext context = context(10, "V1", "model-a", "embed-a", "d".repeat(64), 5);
        long runId = addRun(10, context);
        long s1 = addSample(runId, "rag-1", "CLARIFY",
                "{\"mode\":\"FULL_AGENT\",\"knowledgeVersion\":\"V1\",\"relevantKnowledgeGroups\":[[\"A\"],[\"B\"],[\"C\"]],\"requiredKnowledgeGroups\":[[\"C\"]]}");
        long s2 = addSample(runId, "rag-2", "CLARIFY", "{\"mode\":\"FULL_AGENT\",\"knowledgeVersion\":\"V1\"}");
        long s3 = addSample(runId, "rag-3", "CLARIFY",
                "{\"mode\":\"FULL_AGENT\",\"knowledgeVersion\":\"V1\",\"relevantKnowledgeGroups\":[],\"requiredKnowledgeGroups\":[]}");
        EvaluationAttempt e1 = addAttempt(runId, s1, "EXECUTION", 1, "RUNNING");
        completeExecution(e1, clarify("按退款成功事件口径解释。"));
        addRetrieval(e1, trace("BUSINESS", "INITIAL", "VECTOR", List.of("X", "A", "B", "Y", "Z")));
        addRetrieval(e1, trace("BUSINESS", "INITIAL", "FINAL_CONTEXT", List.of("A", "B")));
        addRetrieval(e1, trace("SCHEMA", "INITIAL", "VECTOR", List.of("S1")));
        EvaluationAttempt e2 = addAttempt(runId, s2, "EXECUTION", 1, "RUNNING");
        completeExecution(e2, clarify("未标注样本。"));
        addRetrieval(e2, trace("BUSINESS", "INITIAL", "VECTOR", List.of("X")));
        EvaluationAttempt e3 = addAttempt(runId, s3, "EXECUTION", 1, "RUNNING");
        completeExecution(e3, clarify("审核无相关知识。"));
        addRetrieval(e3, trace("BUSINESS", "INITIAL", "VECTOR", List.of("X", "Y")));

        EvaluationReportVO report = service.report(runId);
        Map<String, EvaluationRagSourceVO> sources = new HashMap<>();
        for (EvaluationRagSourceVO source : report.getRagSources()) {
            sources.put(source.getKey(), source);
        }
        assertTrue(sources.containsKey("BUSINESS|INITIAL|VECTOR"));
        assertTrue(sources.containsKey("BUSINESS|INITIAL|FINAL_CONTEXT"));
        assertTrue(sources.containsKey("SCHEMA|INITIAL|VECTOR"));
        EvaluationRagSummary vector = sources.get("BUSINESS|INITIAL|VECTOR").getSummary();
        assertEquals(1, vector.getRecall().getApplicableCount());
        assertEquals(2, vector.getRecall().getNotApplicableCount());
        assertDecimal("0.666666666667", vector.getRecall().getValue());
        assertDecimal("0.4", vector.getPrecision().getValue());
        assertDecimal("0.5", vector.getMrr().getValue());
        assertEquals(Integer.valueOf(0), vector.getRequiredCompleteness().getNumerator());
        assertEquals(Integer.valueOf(1), vector.getRequiredCompleteness().getDenominator());
        assertDecimal("0", vector.getRequiredCompleteness().getValue());

        EvaluationRagSummary finalContext = sources.get("BUSINESS|INITIAL|FINAL_CONTEXT").getSummary();
        assertDecimal("0.666666666667", finalContext.getRecall().getValue());
        assertDecimal("1", finalContext.getPrecision().getValue());
        assertDecimal("1", finalContext.getMrr().getValue());

        EvaluationRagSummary schema = sources.get("SCHEMA|INITIAL|VECTOR").getSummary();
        assertDecimal("0", schema.getRecall().getValue());
        assertDecimal("0", schema.getPrecision().getValue());
        assertDecimal("0", schema.getMrr().getValue());

        EvaluationSampleReportVO first = report.getSamples().get(0);
        EvaluationSampleRetrievalVO vectorView = first.getRetrievals().stream()
                .filter(item -> "VECTOR".equals(item.getSource())).findFirst().orElseThrow();
        assertDecimal("0.666666666667", vectorView.getMetrics().getRecall());
        assertDecimal("0.4", vectorView.getMetrics().getPrecision());
        assertDecimal("0.5", vectorView.getMetrics().getMrr());
        assertEquals(Boolean.FALSE, vectorView.getMetrics().getRequiredComplete());
        assertEquals(5, vectorView.getMetrics().getActualReturnedCount());
        assertEquals(5, vectorView.getHits().size());
        assertEquals("X", vectorView.getHits().getFirst().getEntryId());
        assertEquals("ACCEPTED", vectorView.getHits().getFirst().getReason());

        EvaluationSampleReportVO second = report.getSamples().get(1);
        assertEquals("NOT_APPLICABLE", second.getRetrievals().getFirst().getMetrics().getStatus());
        assertEquals("UNLABELLED", second.getRetrievals().getFirst().getMetrics().getApplicabilityReason());
        EvaluationSampleReportVO third = report.getSamples().get(2);
        assertEquals("AUDITED_EMPTY", third.getRetrievals().getFirst().getMetrics().getApplicabilityReason());
        assertEquals(2, third.getRetrievals().getFirst().getMetrics().getUnrelatedRecallCount());
    }

    private AgentTurnVO clarify(String message) {
        AgentTurnVO answer = new AgentTurnVO();
        answer.setStatus("CLARIFY");
        answer.setMessage(message);
        answer.setDurationMs(9L);
        return answer;
    }

    private EvaluationRetrievalTrace trace(String domain, String phase, String source, List<String> ids) {
        EvaluationRetrievalTrace trace = new EvaluationRetrievalTrace();
        trace.setDomain(domain);
        trace.setPhase(phase);
        trace.setSource(source);
        trace.setQuery("问题");
        trace.setRequestedK(5);
        int rank = 1;
        for (String id : ids) {
            EvaluationRetrievedHit hit = new EvaluationRetrievedHit();
            hit.setRank(rank++);
            hit.setEntryId(id);
            hit.setReason("ACCEPTED");
            hit.setTitle("知识-" + id);
            hit.setKnowledgeType("METRIC_DEFINITION");
            trace.getHits().add(hit);
        }
        return trace;
    }

    @Test
    void scoringErrorBaselineErrorAndCancellationCannotPassBatch() throws Exception {
        addStandard(1, 10, "黄金评测集", "V1", "reviewer-a");
        EvaluationRunContext context = context(10, "V1", "model-a", "embed-a", "d".repeat(64), 5);
        long runId = addRun(10, context);
        long s1 = addSample(runId, "s1", "QUERY", queryDefinition());
        long s2 = addSample(runId, "s2", "QUERY", queryDefinition());
        long s3 = addSample(runId, "s3", "QUERY", queryDefinition());
        long s4 = addSample(runId, "s4", "QUERY", queryDefinition());
        long s5 = addSample(runId, "s5", "QUERY", queryDefinition());
        referenceFailures.put(caseRows.get(sampleRows.get(runId).get(0).getCaseId()).getId(),
                EvaluationReferenceResult.failure("REFERENCE_SNAPSHOT_MISMATCH"));
        List<EvaluationRunSample> rows = sampleRows.get(runId);
        EvaluationAttempt e1 = addAttempt(runId, rows.get(0).getId(), "EXECUTION", 1, "RUNNING");
        completeExecution(e1, queryAnswer("1095.00"));
        EvaluationAttempt sc1 = addAttempt(runId, rows.get(0).getId(), "SCORING", 1, "COMPLETED");
        addScore(runId, rows.get(0).getId(), sc1, "SUCCESS", new BigDecimal("0.75"), "SCORED", "{\"claims\":[]}");

        EvaluationAttempt e2 = addAttempt(runId, rows.get(1).getId(), "EXECUTION", 1, "RUNNING");
        completeExecution(e2, queryAnswer("1095.00"));
        EvaluationAttempt sc2 = addAttempt(runId, rows.get(1).getId(), "SCORING", 1, "ERROR");
        sc2.setErrorCode("JUDGE_UNAVAILABLE");
        addScore(runId, rows.get(1).getId(), sc2, "ERROR", null, "JUDGE_UNAVAILABLE", "{\"claims\":[]}");

        EvaluationAttempt e3 = addAttempt(runId, rows.get(2).getId(), "EXECUTION", 1, "RUNNING");
        completeExecution(e3, queryAnswer("1095.00"));
        EvaluationAttempt sc3 = addAttempt(runId, rows.get(2).getId(), "SCORING", 1, "COMPLETED");
        addScore(runId, rows.get(2).getId(), sc3, "NOT_APPLICABLE", null, "NO_RESPONSE", "{\"claims\":[]}");

        EvaluationAttempt e4 = addAttempt(runId, rows.get(3).getId(), "EXECUTION", 1, "RUNNING");
        completeExecution(e4, queryAnswer("1095.00"));

        rows.get(4).setStatus("CANCELLED");
        EvaluationAttempt e5 = addAttempt(runId, rows.get(4).getId(), "EXECUTION", 1, "CANCELLED");
        e5.setErrorCode("RUN_CANCELLED");

        EvaluationReportVO report = service.report(runId);
        assertEquals(5, report.getBusiness().getQueryExpectedCount());
        assertEquals(4, report.getBusiness().getExecutionSuccessCount());
        assertDecimal("0.8", report.getBusiness().getExecutionSuccessRate());
        assertEquals(1, report.getBusiness().getBaselineErrorCount());
        assertEquals(1, report.getBusiness().getScoringErrorCount());
        assertEquals(1, report.getBusiness().getCancelledCount());
        assertEquals(3, report.getBusiness().getResultMatchedCount());
        assertDecimal("0.6", report.getBusiness().getResultAccuracyRate());
        assertEquals("INCOMPLETE", report.getQualityStatus());
        assertEquals(5, report.getFaithfulness().getTotalSamples());
        assertEquals(1, report.getFaithfulness().getScoredSamples());
        assertEquals(1, report.getFaithfulness().getNotApplicableSamples());
        assertEquals(1, report.getFaithfulness().getErrorSamples());
        assertEquals(2, report.getFaithfulness().getMissingSamples());
        assertDecimal("0.75", report.getFaithfulness().getAverageScore());
        assertDecimal("0.6", report.getFaithfulness().getCompletionRate());
        EvaluationSampleReportVO baseline = report.getSamples().get(0);
        assertEquals(Boolean.TRUE, baseline.getBaselineError());
        assertEquals("ERROR", baseline.getReferenceStatus());
        assertEquals("REFERENCE_SNAPSHOT_MISMATCH", baseline.getReferenceErrorCode());
        assertNull(baseline.getComparison());
        assertTrue(baseline.getExecutionSucceeded());
        EvaluationSampleReportVO scoringError = report.getSamples().get(1);
        assertTrue(scoringError.getScoringError());
        assertEquals("ERROR", scoringError.getScoringStatus());
        assertEquals("JUDGE_UNAVAILABLE", scoringError.getScoringReason());
        assertNull(scoringError.getFaithfulnessScore());
        assertEquals("CANCELLED", report.getSamples().get(4).getActualRoute());
    }

    @Test
    void includesAuditLinkSqlParametersAndLatency() throws Exception {
        addStandard(1, 10, "黄金评测集", "V1", "reviewer-a");
        EvaluationRunContext context = context(10, "V1", "model-a", "embed-a", "d".repeat(64), 5);
        long runId = addRun(10, context);
        long sampleId = addSample(runId, "audit", "QUERY", queryDefinition());
        EvaluationAttempt execution = addAttempt(runId, sampleId, "EXECUTION", 1, "RUNNING");
        AgentTurnVO answer = queryAnswer("1095.00");
        answer.setSql(null);
        answer.setSqlParameters(null);
        completeExecution(execution, answer);
        Map<String, Object> link = new HashMap<>();
        link.put("agent_run_id", "agent-run-1");
        link.put("baseline_id", "baseline");
        link.put("conversation_id", 5L);
        link.put("turn_id", 7L);
        linkRows.put(execution.getId(), link);
        Map<String, Object> audit = new HashMap<>();
        audit.put("normalizedSql", "SELECT SUM(amount) AS value FROM order_events WHERE event_type = ?");
        audit.put("parameterJson", "[\"PAYMENT\"]");
        audit.put("validationStatus", "QUERY");
        audit.put("executedAt", "2026-12-17T04:00:01Z");
        audit.put("durationMs", 20L);
        audit.put("rowCount", 1);
        audit.put("truncated", false);
        audit.put("modelId", "model-a");
        audit.put("promptVersion", "CHAT-SQL-PROMPT-2");
        EvaluationRuntimeService runtime = mock(EvaluationRuntimeService.class);
        when(runtime.audits("agent-run-1")).thenReturn(List.of(audit));
        when(registry.runtime("baseline")).thenReturn(runtime);
        EvaluationReportVO report = service.report(runId);
        EvaluationSampleReportVO sample = report.getSamples().getFirst();
        assertNotNull(sample.getAudit());
        assertEquals("agent-run-1", sample.getAudit().getAgentRunId());
        assertEquals(7L, sample.getAudit().getTurnId());
        assertEquals("SELECT SUM(amount) AS value FROM order_events WHERE event_type = ?", sample.getSql());
        assertEquals(List.of("PAYMENT"), sample.getSqlParameters());
        assertEquals(Instant.parse("2026-12-17T04:00:01Z"), sample.getAudit().getExecutedAt());
        assertEquals(37L, sample.getDurationMs());
        assertTrue(sample.getQueryExecuted());
        assertTrue(sample.getExecutionSucceeded());
        assertTrue(sample.getComparison().getConditionsMatch());
        assertTrue(sample.getComparison().getResultMatch());
    }

    @Test
    void comparisonComputesDeltasOnlyForComparableRunsAndShowsReviewedStandards() throws Exception {
        addStandard(1, 10, "黄金评测集", "V1", "reviewer-a");
        addStandard(2, 20, "黄金评测集", "V2", "reviewer-b");
        EvaluationRunContext baseContext = context(10, "V1", "model-a", "embed-a", "d".repeat(64), 5);
        EvaluationRunContext targetContext = context(10, "V1", "model-b", "embed-b", "d".repeat(64), 5);
        EvaluationRunContext newRuleContext = context(20, "V2", "model-a", "embed-a", "d".repeat(64), 5);
        long baseRun = addRun(10, baseContext);
        long targetRun = addRun(10, targetContext);
        long newRuleRun = addRun(20, newRuleContext);
        String definition = queryDefinition();
        long baseSample = addSample(baseRun, "c1", "QUERY", definition);
        long targetSample = addSample(targetRun, "c1", "QUERY", definition);
        long newRuleSample = addSample(newRuleRun, "c1", "QUERY", definition);
        EvaluationAttempt baseExecution = addAttempt(baseRun, baseSample, "EXECUTION", 1, "RUNNING");
        completeExecution(baseExecution, queryAnswer("1095.00"));
        addRetrieval(baseExecution, trace("BUSINESS", "INITIAL", "VECTOR", List.of("A")));
        EvaluationAttempt baseScoring = addAttempt(baseRun, baseSample, "SCORING", 1, "COMPLETED");
        addScore(baseRun, baseSample, baseScoring, "SUCCESS", new BigDecimal("0.75"), "SCORED", "{\"claims\":[]}");
        EvaluationAttempt targetExecution = addAttempt(targetRun, targetSample, "EXECUTION", 1, "RUNNING");
        completeExecution(targetExecution, queryAnswer("1095.00"));
        addRetrieval(targetExecution, trace("BUSINESS", "INITIAL", "VECTOR", List.of("A", "B")));
        EvaluationAttempt targetScoring = addAttempt(targetRun, targetSample, "SCORING", 1, "COMPLETED");
        addScore(targetRun, targetSample, targetScoring, "SUCCESS", new BigDecimal("1.00"), "SCORED", "{\"claims\":[]}");
        EvaluationAttempt newRuleExecution = addAttempt(newRuleRun, newRuleSample, "EXECUTION", 1, "RUNNING");
        completeExecution(newRuleExecution, queryAnswer("1095.00"));

        EvaluationReportComparisonVO comparable = service.compare(baseRun, targetRun);
        assertTrue(comparable.getComparable());
        assertTrue(comparable.getIncompatibilityReasons().isEmpty());
        assertTrue(comparable.getExperimentalChanges().stream().anyMatch(item -> item.contains("被测模型")));
        assertTrue(comparable.getExperimentalChanges().stream().anyMatch(item -> item.contains("Embedding")));
        EvaluationMetricDeltaVO faithfulness = comparable.getMetricDeltas().stream()
                .filter(item -> "faithfulness.averageScore".equals(item.getKey())).findFirst().orElseThrow();
        assertDecimal("0.25", faithfulness.getDelta());
        EvaluationMetricDeltaVO recall = comparable.getMetricDeltas().stream()
                .filter(item -> "rag:BUSINESS|INITIAL|VECTOR:recall".equals(item.getKey())).findFirst().orElseThrow();
        assertDecimal("0.333333333334", recall.getDelta());
        assertEquals(1, comparable.getSamples().size());
        EvaluationSampleComparisonVO sample = comparable.getSamples().getFirst();
        assertNotNull(sample.getBase());
        assertNotNull(sample.getTarget());
        assertTrue(sample.getDeltas().stream().anyMatch(item -> "faithfulness".equals(item.getKey())
                && item.getDelta() != null && item.getDelta().compareTo(new BigDecimal("0.25")) == 0));
        assertTrue(sample.getDeltas().stream().anyMatch(item -> "rag:BUSINESS|INITIAL|VECTOR:recall".equals(item.getKey())
                && item.getDelta().compareTo(new BigDecimal("0.333333333334")) == 0));
        assertEquals("reviewer-a", comparable.getBase().getStandard().getReviewedBy());
        assertEquals("reviewer-a", comparable.getTarget().getStandard().getReviewedBy());

        EvaluationReportComparisonVO differentRule = service.compare(baseRun, newRuleRun);
        assertFalse(differentRule.getComparable());
        assertTrue(differentRule.getIncompatibilityReasons().stream().anyMatch(item -> item.contains("标准版本不同")));
        assertTrue(differentRule.getMetricDeltas().isEmpty());
        assertTrue(differentRule.getSamples().getFirst().getDeltas().isEmpty());
        assertEquals("reviewer-a", differentRule.getBase().getStandard().getReviewedBy());
        assertEquals("reviewer-b", differentRule.getTarget().getStandard().getReviewedBy());
        assertEquals("旧口径审核", differentRule.getBase().getStandard().getChangeReason());
        assertEquals("新口径待并排查看", differentRule.getTarget().getStandard().getChangeReason());
        assertNotNull(differentRule.getTarget().getStandard().getReviewedAt());
    }

    @Test
    void deniesNonAdminBeforeReadingReportData() {
        for (String role : List.of("OPERATOR", "CUSTOMER")) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    "user", "", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
            assertThrows(AccessDeniedException.class, () -> service.report(1L));
            assertThrows(AccessDeniedException.class, () -> service.compare(1L, 2L));
        }
        verifyNoInteractions(runs, versions, datasets, samples, cases, attempts, scores, retrievals, links, references, registry);
    }

    @Test
    void rejectsLegacyEngineAndDifferentVectorAlgorithmWithoutInventingDeltas() {
        addStandard(1,10,"PG标准","V1","reviewer");
        EvaluationRunContext base=context(10,"V1","model","embed","d".repeat(64),5);
        long baseline=addRun(10,base);
        EvaluationRunContext legacy=context(10,"V1","model","embed","d".repeat(64),5);
        legacy.setDatabaseEngine("MYSQL");
        EvaluationReportComparisonVO result=service.compare(baseline,addRun(10,legacy));
        assertFalse(result.getComparable());assertTrue(result.getMetricDeltas().isEmpty());
        EvaluationRunContext changed=context(10,"V1","model","embed","d".repeat(64),5);
        com.commerce.dataagent.domain.dto.VectorSpace space=changed.getKnowledgeSpace();
        changed.setKnowledgeSpace(new com.commerce.dataagent.domain.dto.VectorSpace(space.id(),space.backendVersion(),space.modelId(),space.dimensions(),space.metric(),"HNSW",space.configDigest(),space.namespace(),space.kind()));
        assertFalse(service.compare(baseline,addRun(10,changed)).getComparable());
    }
}
