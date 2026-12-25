package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.vo.agent.AgentConditionsVO;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.integration.evaluation.*;
import com.commerce.dataagent.mapper.evaluation.*;
import com.commerce.dataagent.security.EvaluationTaskIdentity;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 持久化评测任务用例：短事务写入 QUEUED、有限并发领取、逐题执行与评分、取消/中断/显式重试。
 *
 * <p>任务执行与评分不在数据库长事务中调用模型或 Worker；评分结果仅能写入仍持有的 RUNNING
 * 尝试，取消后到达的响应会被忽略。重试创建新的尝试编号并保留旧记录，重评分只复用已完成执行
 * 的证据，不重新运行 Agent。
 */
@Service
public class EvaluationRunService {
    private final EvaluationExecutionService execution;
    private final EvaluationRunPersistenceService persistence;
    private final EvaluationCaseMapper cases;
    private final EvaluationRunMapper runs;
    private final EvaluationRunSampleMapper samples;
    private final EvaluationAttemptMapper attempts;
    private final EvaluationScoreMapper scores;
    private final EvaluationRetrievalRecordMapper retrievals;
    private final EvaluationScoringProperties scoring;
    private final EvaluationRunProperties properties;
    private final RagasClient ragas;
    private final Executor executor;
    private final Clock clock;
    private final Semaphore slots;
    private final String instanceId = UUID.randomUUID().toString();
    private final AtomicBoolean recovered = new AtomicBoolean();
    private final Set<String> activeTokens = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    public EvaluationRunService(EvaluationExecutionService execution, EvaluationRunPersistenceService persistence,
            EvaluationCaseMapper cases, EvaluationRunMapper runs,
            EvaluationRunSampleMapper samples, EvaluationAttemptMapper attempts, EvaluationScoreMapper scores,
            EvaluationRetrievalRecordMapper retrievals, EvaluationScoringProperties scoring,
            EvaluationRunProperties properties, RagasClient ragas,
            @Qualifier("evaluationRunExecutor") Executor executor, Clock clock) {
        this.execution = execution;
        this.persistence = persistence;
        this.cases = cases;
        this.runs = runs;
        this.samples = samples;
        this.attempts = attempts;
        this.scores = scores;
        this.retrievals = retrievals;
        this.scoring = scoring;
        this.properties = properties;
        this.ragas = ragas;
        this.executor = executor;
        this.clock = clock;
        this.slots = new Semaphore(properties.checkedConcurrency());
    }

    public EvaluationRunVO create(EvaluationRunStartRequest request) {
        String owner = KnowledgePermissions.requireAdmin();
        requireEnabled();
        if (!scoring.judgeValid()) {
            throw AnalyticsFailure.unavailable("评判配置未配置完整，无法创建评测任务。");
        }
        validateRequest(request);
        EvaluationRunContext context;
        try {
            context = execution.prepare(request.getDatasetVersionId(), request.getBaselineId(),
                    request.getBaselineHash(), request.getAsOf(), request.getTopK(), request.getMode());
        } catch (IllegalArgumentException invalid) {
            throw EvaluationFailure.invalid(List.of(new EvaluationValidationIssue("request", "INVALID",
                    "评测任务配置无效或基线不一致。")));
        } catch (IllegalStateException unavailable) {
            throw AnalyticsFailure.unavailable("隔离基线未就绪或事实指纹已变化。");
        }
        List<EvaluationCase> selected = cases.list(request.getDatasetVersionId());
        if (selected.isEmpty()) {
            throw EvaluationFailure.invalid(List.of(new EvaluationValidationIssue("datasetVersionId", "EMPTY",
                    "已发布标准没有样本。")));
        }
        EvaluationRun run = new EvaluationRun();
        run.setDatasetVersionId(request.getDatasetVersionId());
        run.setMode(request.getMode());
        run.setStatus("QUEUED");
        run.setQualityStatus("INCOMPLETE");
        run.setBaselineId(request.getBaselineId());
        run.setBaselineHash(request.getBaselineHash());
        run.setAsOf(request.getAsOf());
        run.setConfigJson(json.writeValueAsString(context));
        run.setRequestedBy(owner);
        List<EvaluationRunSample> rows = new ArrayList<>();
        for (EvaluationCase item : selected) {
            EvaluationRunSample row = new EvaluationRunSample();
            row.setRunId(0L);
            row.setDatasetVersionId(request.getDatasetVersionId());
            row.setCaseId(item.getId());
            row.setStatus("PENDING");
            rows.add(row);
        }
        persistence.createRun(run, rows);
        return view(requireRun(run.getId()));
    }

    public List<EvaluationRunVO> list(int limit, int offset) {
        KnowledgePermissions.requireAdmin();
        if (limit < 1 || limit > 100 || offset < 0 || offset > 100000) {
            throw EvaluationFailure.invalid(List.of(new EvaluationValidationIssue("pagination", "RANGE",
                    "分页范围无效。")));
        }
        List<EvaluationRunVO> result = new ArrayList<>();
        for (EvaluationRun run : runs.list(limit, offset)) {
            result.add(view(run));
        }
        return result;
    }

    public EvaluationRunVO read(long id) {
        KnowledgePermissions.requireAdmin();
        return view(requireRun(id));
    }

    public EvaluationRunVO cancel(long id) {
        KnowledgePermissions.requireAdmin();
        persistence.cancel(id);
        return view(requireRun(id));
    }

    public EvaluationRunVO retry(long id) {
        KnowledgePermissions.requireAdmin();
        requireEnabled();
        persistence.retry(id);
        return view(requireRun(id));
    }

    public EvaluationRunVO rescore(long id) {
        KnowledgePermissions.requireAdmin();
        requireEnabled();
        EvaluationRun run = requireRun(id);
        if ("QUEUED".equals(run.getStatus()) || "RUNNING".equals(run.getStatus())) {
            throw EvaluationFailure.conflict();
        }
        EvaluationRunContext context = readContext(run);
        for (EvaluationRunSample sample : samples.list(id)) {
            if (!"COMPLETED".equals(sample.getStatus())) {
                continue;
            }
            EvaluationAttempt executed = attempts.latestCompleted(id, sample.getId(), "EXECUTION");
            if (executed == null) {
                continue;
            }
            EvaluationAttempt scoringAttempt = persistence.newAttempt(id, sample.getId(), "SCORING", null);
            if (!persistence.startScoringAttempt(scoringAttempt.getId(), id, sample.getId(), null, false)) {
                continue;
            }
            EvaluationExecutionResult result = readSnapshot(executed);
            scoreAttempt(run, context, sample, executed.getId(), scoringAttempt.getId(), result, null, false);
        }
        return view(requireRun(id));
    }

    /** 定时任务入口：恢复遗留任务、按有限并发领取一个 QUEUED 任务并提交执行器。 */
    public void processNext() {
        if (!properties.isEnabled()) {
            return;
        }
        ensureRecovered();
        interruptStale(clock.instant(), false);
        if (!slots.tryAcquire()) {
            return;
        }
        Long id = runs.nextQueued();
        if (id == null) {
            slots.release();
            return;
        }
        String token = instanceId + ":" + UUID.randomUUID();
        Instant leaseUntil = clock.instant().plusSeconds(properties.checkedLeaseSeconds());
        if (runs.claim(id, token, leaseUntil) != 1) {
            slots.release();
            return;
        }
        EvaluationRun claimed = runs.findById(id);
        if (claimed == null) {
            persistence.failRun(id, token);
            slots.release();
            return;
        }
        activeTokens.add(token);
        try {
            executor.execute(() -> {
                try {
                    EvaluationTaskIdentity.runAsAdmin(claimed.getRequestedBy(), () -> {
                        executeRun(claimed, token);
                        return null;
                    });
                } catch (RuntimeException failure) {
                    persistence.failRun(id, token);
                } finally {
                    activeTokens.remove(token);
                    slots.release();
                }
            });
        } catch (RuntimeException rejected) {
            activeTokens.remove(token);
            persistence.failRun(id, token);
            slots.release();
        }
    }

    /** 服务启动时调用一次：把旧实例遗留或租约过期的 RUNNING 任务标记为 INTERRUPTED。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        if (recovered.compareAndSet(false, true)) {
            try {
                interruptStale(clock.instant(), true);
            } catch (RuntimeException unavailable) {
                recovered.set(false);
            }
        }
    }

    int interruptStale(Instant now, boolean startup) {
        int interrupted = 0;
        for (Long id : runs.runningIds()) {
            EvaluationRun run = runs.findById(id);
            if (run != null && run.getClaimToken() != null && activeTokens.contains(run.getClaimToken())) {
                continue;
            }
            if (persistence.interruptIfStale(id, now, instanceId, startup)) {
                interrupted++;
            }
        }
        return interrupted;
    }

    private void ensureRecovered() {
        if (recovered.compareAndSet(false, true)) {
            try {
                interruptStale(clock.instant(), true);
            } catch (RuntimeException unavailable) {
                recovered.set(false);
                throw unavailable;
            }
        }
    }

    private void executeRun(EvaluationRun run, String token) {
        EvaluationRunContext context = readContext(run);
        long leaseSeconds = properties.checkedLeaseSeconds();
        for (EvaluationRunSample sample : samples.list(run.getId())) {
            if (!owns(run.getId(), token)) {
                return;
            }
            if (!"PENDING".equals(sample.getStatus())) {
                continue;
            }
            if (!persistence.touchLease(run.getId(), token, clock.instant().plusSeconds(leaseSeconds))) {
                return;
            }
            EvaluationAttempt executionAttempt;
            EvaluationExecutionResult result;
            try {
                executionAttempt = persistence.newAttempt(run.getId(), sample.getId(), "EXECUTION", token);
                result = execution.executeInternal(run.getId(), sample.getId(), executionAttempt.getId());
            } catch (RuntimeException failure) {
                // 执行失败已由执行尝试持久化为 ERROR；取消或租约丢失时立即停止后续分派。
                if (!owns(run.getId(), token)) {
                    return;
                }
                continue;
            }
            if (!owns(run.getId(), token)) {
                return;
            }
            if (!persistence.touchLease(run.getId(), token, clock.instant().plusSeconds(leaseSeconds))) {
                return;
            }
            EvaluationAttempt scoringAttempt = persistence.newAttempt(run.getId(), sample.getId(), "SCORING", token);
            if (!persistence.startScoringAttempt(scoringAttempt.getId(), run.getId(), sample.getId(), token, true)) {
                return;
            }
            scoreAttempt(run, context, sample, executionAttempt.getId(), scoringAttempt.getId(), result, token, true);
            if (!persistence.touchLease(run.getId(), token, clock.instant().plusSeconds(leaseSeconds))) {
                return;
            }
        }
        persistence.completeRun(run.getId(), token, "INCOMPLETE");
    }

    private void scoreAttempt(EvaluationRun run, EvaluationRunContext context, EvaluationRunSample sample,
            long executionAttemptId, long scoringAttemptId, EvaluationExecutionResult result,
            String claimToken, boolean live) {
        com.commerce.dataagent.integration.observability.ObservationContext.ObservationScope scope =
                com.commerce.dataagent.integration.observability.ObservationContext.openRoot(Map.of(
                        "evaluationRunId", String.valueOf(run.getId()),
                        "sampleId", String.valueOf(sample.getId()),
                        "attemptId", String.valueOf(scoringAttemptId),
                        "sourceAttemptId", String.valueOf(executionAttemptId)));
        try {
            scoreAttemptWithScope(run, context, sample, executionAttemptId, scoringAttemptId,
                    result, claimToken, live);
        } finally {
            scope.close();
        }
    }

    private void scoreAttemptWithScope(EvaluationRun run, EvaluationRunContext context, EvaluationRunSample sample,
            long executionAttemptId, long scoringAttemptId, EvaluationExecutionResult result,
            String claimToken, boolean live) {
        ScoringOutcome outcome;
        try {
            if (result == null) {
                outcome = clientFailure("INVALID_OUTPUT", context, executionAttemptId);
            } else {
                EvaluationCase item = cases.findById(sample.getCaseId());
                if (item == null) {
                    outcome = clientFailure("INVALID_OUTPUT", context, executionAttemptId);
                } else {
                    String response = explanationText(result.answer());
                    AgentConditionsVO conditions = result.answer() == null ? null : result.answer().getConditions();
                    List<String> contexts = scoringContexts(executionAttemptId, conditions);
                    if (response.isBlank()) {
                        outcome = localNotApplicable("NO_RESPONSE", context, executionAttemptId);
                    } else if (contexts.isEmpty()) {
                        outcome = localNotApplicable("NO_CONTEXT", context, executionAttemptId);
                    } else {
                        ScoreRequest request = new ScoreRequest(1, String.valueOf(run.getId()),
                                String.valueOf(sample.getId()), String.valueOf(scoringAttemptId),
                                "faithfulness", "1", item.getQuestion(), response, contexts, context.getJudgeConfigId());
                        try {
                            ScoreResponse responseFromWorker = ragas.score(request, context.getJudgeConfigHash(),
                                    context.getJudgeEngineVersion());
                            outcome = workerOutcome(responseFromWorker, context, executionAttemptId);
                        } catch (RagasClientException failure) {
                            outcome = clientFailure(failure.getReason(), context, executionAttemptId);
                        } catch (RuntimeException failure) {
                            outcome = clientFailure("INVALID_OUTPUT", context, executionAttemptId);
                        }
                    }
                }
            }
        } catch (RuntimeException failure) {
            outcome = clientFailure("INVALID_OUTPUT", context, executionAttemptId);
        }
        String details = scoringDetails(outcome, context, executionAttemptId);
        String snapshot = json.writeValueAsString(Map.of(
                "metricId", "faithfulness", "metricVersion", "1",
                "status", outcome.status, "reason", outcome.reason));
        persistence.storeScoringResult(run.getId(), sample.getId(), scoringAttemptId, claimToken, live,
                outcome.status, outcome.attemptStatus, outcome.reason, outcome.score, details, snapshot);
    }

    private ScoringOutcome workerOutcome(ScoreResponse response, EvaluationRunContext context, long executionAttemptId) {
        List<Map<String, Object>> claims = new ArrayList<>();
        if (response.claims() != null) {
            for (ScoreResponse.Claim claim : response.claims()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("statement", claim.statement());
                item.put("supported", claim.supported());
                claims.add(item);
            }
        }
        String attemptStatus = "ERROR".equals(response.status()) ? "ERROR" : "COMPLETED";
        return new ScoringOutcome(response.status(), attemptStatus, response.reason(), response.score(),
                claims, response.engineVersion(), response.judgeConfigHash(), "WORKER", executionAttemptId);
    }

    private ScoringOutcome localNotApplicable(String reason, EvaluationRunContext context, long executionAttemptId) {
        return new ScoringOutcome("NOT_APPLICABLE", "COMPLETED", reason, null, List.of(),
                context.getJudgeEngineVersion(), context.getJudgeConfigHash(), "LOCAL", executionAttemptId);
    }

    private ScoringOutcome clientFailure(String reason, EvaluationRunContext context, long executionAttemptId) {
        return new ScoringOutcome("ERROR", "ERROR", reason, null, List.of(),
                context.getJudgeEngineVersion(), context.getJudgeConfigHash(), "CLIENT", executionAttemptId);
    }

    private String scoringDetails(ScoringOutcome outcome, EvaluationRunContext context, long executionAttemptId) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("engineVersion", outcome.engineVersion);
        details.put("judgeConfigHash", outcome.judgeConfigHash);
        details.put("judgeConfigId", context.getJudgeConfigId());
        details.put("executionAttemptId", outcome.executionAttemptId);
        details.put("source", outcome.source);
        details.put("reason", outcome.reason);
        details.put("claims", outcome.claims);
        return json.writeValueAsString(details);
    }

    private String explanationText(AgentTurnVO answer) {
        if (answer == null) {
            return "";
        }
        if (answer.getCalculation() != null && !answer.getCalculation().isBlank()) {
            return answer.getCalculation();
        }
        if ("EXPLAIN".equals(answer.getStatus()) && answer.getMessage() != null && !answer.getMessage().isBlank()) {
            return answer.getMessage();
        }
        return "";
    }

    private List<String> scoringContexts(long executionAttemptId, AgentConditionsVO conditions) {
        LinkedHashSet<String> contexts = new LinkedHashSet<>();
        int totalChars = 0;
        int maxChars = 50000;
        if (conditions != null) {
            try {
                String conditionText = truncateCodePoints("任务条件：" + json.writeValueAsString(conditions), 16000);
                if (contexts.add(conditionText)) {
                    totalChars += conditionText.length();
                }
            } catch (RuntimeException ignored) {
                // 条件不可序列化时不阻断评分，仍使用检索证据。
            }
        }
        List<EvaluationRetrievalTrace> traces = new ArrayList<>();
        for (EvaluationRetrievalRecord record : retrievals.forAttempt(executionAttemptId)) {
            try {
                EvaluationRetrievalTrace trace = json.readValue(record.getEvidenceJson(), EvaluationRetrievalTrace.class);
                if (trace != null && "BUSINESS".equals(trace.getDomain()) && trace.getHits() != null) {
                    traces.add(trace);
                }
            } catch (RuntimeException ignored) {
                // 单条证据损坏时继续使用其余已记录证据。
            }
        }
        boolean found = addContexts(traces, Set.of("FINAL_CONTEXT", "RULE_SNAPSHOT"), contexts, totalChars, maxChars);
        if (!found) {
            // 解释/澄清等不经 SqlAgent 的路径没有 FINAL_CONTEXT，使用已召回并核验的合并知识上下文。
            addContexts(traces, Set.of("MERGED", "EXACT_ALIAS", "VECTOR"), contexts, totalChars, maxChars);
        }
        return new ArrayList<>(contexts);
    }

    private boolean addContexts(List<EvaluationRetrievalTrace> traces, Set<String> sources,
            LinkedHashSet<String> contexts, int initialChars, int maxChars) {
        int totalChars = initialChars;
        boolean added = false;
        for (EvaluationRetrievalTrace trace : traces) {
            if (!sources.contains(trace.getSource())) {
                continue;
            }
            for (EvaluationRetrievedHit hit : trace.getHits()) {
                if (hit == null || !"ACCEPTED".equals(hit.getReason()) || hit.getBody() == null) {
                    continue;
                }
                String body = hit.getBody();
                if (body.isBlank()) {
                    continue;
                }
                String bounded = truncateCodePoints(body.strip(), 16000);
                if (contexts.contains(bounded) || contexts.size() >= 64) {
                    continue;
                }
                if (totalChars + bounded.length() > maxChars && contexts.size() > 1) {
                    continue;
                }
                if (contexts.add(bounded)) {
                    totalChars += bounded.length();
                    added = true;
                }
            }
        }
        return added;
    }

    private String truncateCodePoints(String value, int maximum) {
        if (value.codePointCount(0, value.length()) <= maximum) {
            return value;
        }
        int end = value.offsetByCodePoints(0, maximum);
        return value.substring(0, end);
    }

    private boolean owns(long runId, String token) {
        EvaluationRun current = runs.findById(runId);
        return current != null && "RUNNING".equals(current.getStatus()) && token.equals(current.getClaimToken());
    }

    private EvaluationExecutionResult readSnapshot(EvaluationAttempt attempt) {
        try {
            return json.readValue(attempt.getSnapshotJson(), EvaluationExecutionResult.class);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private EvaluationRunContext readContext(EvaluationRun run) {
        try {
            return json.readValue(run.getConfigJson(), EvaluationRunContext.class);
        } catch (RuntimeException invalid) {
            throw new IllegalStateException("评测任务配置无法解析。");
        }
    }

    private EvaluationRun requireRun(long id) {
        EvaluationRun run = runs.findById(id);
        if (run == null) {
            throw EvaluationFailure.missing();
        }
        return run;
    }

    private EvaluationRunVO view(EvaluationRun run) {
        EvaluationRunVO view = new EvaluationRunVO();
        view.setId(run.getId());
        view.setDatasetVersionId(run.getDatasetVersionId());
        view.setMode(run.getMode());
        view.setStatus(run.getStatus());
        view.setQualityStatus(run.getQualityStatus());
        view.setBaselineId(run.getBaselineId());
        view.setBaselineHash(run.getBaselineHash());
        view.setAsOf(run.getAsOf());
        view.setRequestedBy(run.getRequestedBy());
        view.setCreatedAt(run.getCreatedAt());
        try {
            EvaluationRunContext context = json.readValue(run.getConfigJson(), EvaluationRunContext.class);
            view.setRuleVersion(context.getRuleVersion());
            view.setKnowledgeIndexVersion(context.getKnowledgeIndexVersion());
            view.setModelId(context.getModelId());
            view.setTopK(context.getTopK());
            view.setJudgeConfigId(context.getJudgeConfigId());
            view.setJudgeConfigHash(context.getJudgeConfigHash());
            view.setJudgeEngineVersion(context.getJudgeEngineVersion());
            view.setJudgePromptVersion(context.getJudgePromptVersion());
            view.setJudgeModel(context.getJudgeModel());
        } catch (RuntimeException ignored) {
            // 摘要只展示可解析配置，不因历史异常配置阻断任务列表读取。
        }
        view.setProgress(progress(run.getId()));
        return view;
    }

    private EvaluationRunProgressVO progress(long runId) {
        List<EvaluationRunSample> rows = samples.list(runId);
        EvaluationRunProgressVO progress = new EvaluationRunProgressVO();
        progress.setTotalSamples(rows.size());
        int terminal = 0;
        for (EvaluationRunSample row : rows) {
            switch (row.getStatus()) {
                case "PENDING" -> progress.setPendingSamples(progress.getPendingSamples() + 1);
                case "RUNNING" -> progress.setRunningSamples(progress.getRunningSamples() + 1);
                case "COMPLETED" -> {
                    progress.setCompletedSamples(progress.getCompletedSamples() + 1);
                    terminal++;
                }
                case "ERROR" -> {
                    progress.setErrorSamples(progress.getErrorSamples() + 1);
                    terminal++;
                }
                case "CANCELLED" -> {
                    progress.setCancelledSamples(progress.getCancelledSamples() + 1);
                    terminal++;
                }
                case "INTERRUPTED" -> {
                    progress.setInterruptedSamples(progress.getInterruptedSamples() + 1);
                    terminal++;
                }
                default -> { }
            }
        }
        for (Map<String, Object> row : scores.latestStatuses(runId)) {
            Object status = row.get("status");
            if ("SUCCESS".equals(status)) {
                progress.setScoreSuccess(progress.getScoreSuccess() + 1);
            } else if ("NOT_APPLICABLE".equals(status)) {
                progress.setScoreNotApplicable(progress.getScoreNotApplicable() + 1);
            } else if ("ERROR".equals(status)) {
                progress.setScoreError(progress.getScoreError() + 1);
            }
        }
        if (!rows.isEmpty()) {
            progress.setCompletedRatio(BigDecimal.valueOf(terminal)
                    .divide(BigDecimal.valueOf(rows.size()), 4, RoundingMode.HALF_UP));
        }
        return progress;
    }

    private void validateRequest(EvaluationRunStartRequest request) {
        if (request == null) {
            throw EvaluationFailure.invalid(List.of(new EvaluationValidationIssue("request", "REQUIRED", "请求不能为空。")));
        }
        List<EvaluationValidationIssue> issues = new ArrayList<>();
        if (request.getDatasetVersionId() == null) {
            issues.add(new EvaluationValidationIssue("datasetVersionId", "REQUIRED", "须指定已发布标准版本。"));
        }
        if (request.getBaselineId() == null || request.getBaselineId().isBlank()) {
            issues.add(new EvaluationValidationIssue("baselineId", "REQUIRED", "须指定服务端基线标识。"));
        }
        if (request.getBaselineHash() == null || !request.getBaselineHash().matches("[a-f0-9]{64}")) {
            issues.add(new EvaluationValidationIssue("baselineHash", "INVALID", "基线摘要须为64位小写十六进制。"));
        }
        if (request.getAsOf() == null) {
            issues.add(new EvaluationValidationIssue("asOf", "REQUIRED", "须指定固定统计截止时刻。"));
        }
        if (request.getTopK() == null || request.getTopK() < 1 || request.getTopK() > 20) {
            issues.add(new EvaluationValidationIssue("topK", "RANGE", "TopK 须为1至20。"));
        }
        if (!"RETRIEVAL_ONLY".equals(request.getMode()) && !"FULL_AGENT".equals(request.getMode())) {
            issues.add(new EvaluationValidationIssue("mode", "MODE", "仅支持 RETRIEVAL_ONLY 或 FULL_AGENT。"));
        }
        if (!issues.isEmpty()) {
            throw EvaluationFailure.invalid(issues);
        }
    }

    private void requireEnabled() {
        if (!properties.isEnabled()) {
            throw AnalyticsFailure.unavailable("评测任务入口已停用，历史标准与报告继续保留。");
        }
    }

    private record ScoringOutcome(String status, String attemptStatus, String reason, BigDecimal score,
            List<Map<String, Object>> claims, String engineVersion, String judgeConfigHash,
            String source, long executionAttemptId) {
    }
}
