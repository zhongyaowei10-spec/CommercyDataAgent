package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.dto.sql.SqlResult;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.rule.evaluation.*;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.mapper.evaluation.*;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 汇总单次评测报告与批次对比。
 *
 * <p>报告复用第 4 组确定性规则：召回、经营对账与行为指标均按当前样本尝试和冻结配置重新计算，
 * 不把缺失评分补成数值；只有相同标准版本、样本集合、数据快照、K、指标定义与兼容评分配置的批次
 * 才计算自动差值，其余批次仅并排展示并说明不可比原因。</p>
 */
@Service
public class EvaluationReportService {
    private static final String DIMENSION_FORMULA = "Recall@K=命中知识组数/标准知识组数；Precision@K=命中相关条目数/实际返回条目数；MRR@K=首个相关条目名次倒数；必需知识齐全率=全部必需组命中样本数/有必需组标注样本数";
    private final EvaluationRunService runService;
    private final EvaluationRunMapper runs;
    private final EvaluationDatasetVersionMapper versions;
    private final EvaluationDatasetMapper datasets;
    private final EvaluationRunSampleMapper samples;
    private final EvaluationCaseMapper cases;
    private final EvaluationAttemptMapper attempts;
    private final EvaluationScoreMapper scores;
    private final EvaluationRetrievalRecordMapper retrievals;
    private final EvaluationExecutionLinkMapper links;
    private final EvaluationReferenceService references;
    private final EvaluationBaselineRegistryService registry;
    private final EvaluationRagMetrics ragMetrics = new EvaluationRagMetrics();
    private final EvaluationBusinessMetrics businessMetrics = new EvaluationBusinessMetrics();
    private final EvaluationResultComparison comparisonRule = new EvaluationResultComparison();
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    public EvaluationReportService(EvaluationRunService runService, EvaluationRunMapper runs,
            EvaluationDatasetVersionMapper versions, EvaluationDatasetMapper datasets,
            EvaluationRunSampleMapper samples, EvaluationCaseMapper cases, EvaluationAttemptMapper attempts,
            EvaluationScoreMapper scores, EvaluationRetrievalRecordMapper retrievals,
            EvaluationExecutionLinkMapper links, EvaluationReferenceService references,
            EvaluationBaselineRegistryService registry, Clock clock) {
        this.runService = runService;
        this.runs = runs;
        this.versions = versions;
        this.datasets = datasets;
        this.samples = samples;
        this.cases = cases;
        this.attempts = attempts;
        this.scores = scores;
        this.retrievals = retrievals;
        this.links = links;
        this.references = references;
        this.registry = registry;
        this.clock = clock;
    }

    public EvaluationReportVO report(long runId) {
        KnowledgePermissions.requireAdmin();
        return buildReport(requireRun(runId));
    }

    public EvaluationReportComparisonVO compare(long baseRunId, long targetRunId) {
        KnowledgePermissions.requireAdmin();
        EvaluationReportVO base = buildReport(requireRun(baseRunId));
        EvaluationReportVO target = buildReport(requireRun(targetRunId));
        return compareReports(base, target);
    }

    private EvaluationReportVO buildReport(EvaluationRun run) {
        EvaluationRunVO runView = runService.read(run.getId());
        EvaluationRunContext context;
        try {
            context = json.readValue(run.getConfigJson(), EvaluationRunContext.class);
        } catch (RuntimeException invalid) {
            throw new IllegalStateException("评测任务配置无法解析。");
        }
        EvaluationStandardVO standard = standard(run.getDatasetVersionId());
        List<EvaluationRunSample> sampleRows = samples.list(run.getId());
        Map<Long, List<EvaluationAttempt>> attemptsBySample = new LinkedHashMap<>();
        for (EvaluationAttempt attempt : attempts.listForRun(run.getId())) {
            attemptsBySample.computeIfAbsent(attempt.getSampleId(), ignored -> new ArrayList<>()).add(attempt);
        }
        Map<Long, List<EvaluationScore>> scoresByAttempt = new HashMap<>();
        for (EvaluationScore score : scores.forRun(run.getId())) {
            scoresByAttempt.computeIfAbsent(score.getAttemptId(), ignored -> new ArrayList<>()).add(score);
        }
        for (List<EvaluationAttempt> list : attemptsBySample.values()) {
            list.sort(Comparator.comparing((EvaluationAttempt attempt) -> attempt.getAttemptNo() == null ? 0 : attempt.getAttemptNo())
                    .thenComparing(attempt -> attempt.getId() == null ? 0L : attempt.getId()));
        }
        Map<String, List<EvaluationRagSampleResult>> sourceResults = new LinkedHashMap<>();
        Map<String, EvaluationRagSourceVO> sourceViews = new LinkedHashMap<>();
        List<EvaluationBusinessSampleOutcome> outcomes = new ArrayList<>();
        List<EvaluationSampleReportVO> sampleReports = new ArrayList<>();
        int scored = 0;
        int notApplicable = 0;
        int scoreErrors = 0;
        int missingScores = 0;
        BigDecimal scoreSum = BigDecimal.ZERO;
        for (EvaluationRunSample sample : sampleRows) {
            EvaluationCase definition = cases.findById(sample.getCaseId());
            if (definition == null) {
                throw EvaluationFailure.missing();
            }
            JsonNode definitionJson = json.readTree(definition.getDefinitionJson());
            List<List<String>> relevantGroups = groups(definitionJson.get("relevantKnowledgeGroups"));
            List<List<String>> requiredGroups = groups(definitionJson.get("requiredKnowledgeGroups"));
            List<EvaluationAttempt> sampleAttempts = attemptsBySample.getOrDefault(sample.getId(), List.of());
            EvaluationAttempt latestExecution = latest(sampleAttempts, "EXECUTION");
            EvaluationAttempt latestScoring = latest(sampleAttempts, "SCORING");
            EvaluationExecutionResult executionResult = executionResult(latestExecution);
            AgentTurnVO answer = executionResult == null ? null : executionResult.answer();
            EvaluationAuditVO audit = audit(latestExecution, context);
            String actualSql = audit != null && audit.getNormalizedSql() != null && !audit.getNormalizedSql().isBlank()
                    ? audit.getNormalizedSql() : answer == null ? null : answer.getSql();
            List<Object> actualParameters = audit != null && audit.getNormalizedSql() != null && !audit.getNormalizedSql().isBlank()
                    ? audit.getParameters() : answer == null || answer.getSqlParameters() == null ? List.of() : answer.getSqlParameters();
            boolean retrievalOnly = "RETRIEVAL_ONLY".equals(run.getMode());
            boolean queryExecuted = !retrievalOnly && ((audit != null && audit.getExecutedAt() != null)
                    || (answer != null && answer.getSqlResult() != null));
            boolean executionSucceeded = !retrievalOnly && latestExecution != null
                    && "COMPLETED".equals(latestExecution.getStatus()) && answer != null
                    && "QUERY".equals(answer.getStatus()) && queryExecuted;
            String actualRoute = actualRoute(answer, sample, retrievalOnly);
            EvaluationReferenceContract contract = contract(definitionJson);
            String referenceStatus = "NOT_CONFIGURED";
            String referenceErrorCode = null;
            boolean baselineError = false;
            EvaluationComparisonResult comparison = null;
            if (contract != null && "QUERY".equals(definition.getExpectedBehavior()) && !retrievalOnly) {
                EvaluationReferenceResult referenceResult;
                try {
                    referenceResult = references.execute(context, definition);
                } catch (RuntimeException failure) {
                    referenceResult = EvaluationReferenceResult.failure("REFERENCE_EXECUTION_FAILED");
                }
                referenceStatus = referenceResult.getStatus();
                referenceErrorCode = referenceResult.getErrorCode();
                baselineError = referenceResult.getBaselineError();
                if (EvaluationReferenceResult.SUCCESS.equals(referenceResult.getStatus())) {
                    SqlResult actualResult = answer == null ? null : answer.getSqlResult();
                    comparison = comparisonRule.compare(contract, actualResult, actualSql, actualParameters);
                }
            } else if (contract != null) {
                referenceStatus = "NOT_APPLICABLE";
            }
            EvaluationScore latestScore = latestScore(latestScoring, scoresByAttempt);
            String scoringStatus = latestScore != null ? latestScore.getStatus()
                    : latestScoring != null && "ERROR".equals(latestScoring.getStatus()) ? "ERROR" : null;
            String scoringReason = latestScore != null ? latestScore.getReason()
                    : latestScoring != null ? latestScoring.getErrorCode() : null;
            BigDecimal faithfulnessScore = latestScore != null && "SUCCESS".equals(latestScore.getStatus())
                    ? latestScore.getScore() : null;
            boolean scoringError = latestScore != null && "ERROR".equals(latestScore.getStatus())
                    || latestScoring != null && "ERROR".equals(latestScoring.getStatus());
            if (faithfulnessScore != null) {
                scored++;
                scoreSum = scoreSum.add(faithfulnessScore);
            } else if ("NOT_APPLICABLE".equals(scoringStatus)) {
                notApplicable++;
            } else if (scoringError) {
                scoreErrors++;
            } else {
                missingScores++;
            }
            EvaluationSampleReportVO sampleReport = new EvaluationSampleReportVO();
            sampleReport.setCaseKey(definition.getCaseKey());
            sampleReport.setQuestion(definition.getQuestion());
            sampleReport.setExpectedBehavior(definition.getExpectedBehavior());
            sampleReport.setSplit(definition.getSplit());
            sampleReport.setRelevantKnowledgeGroups(relevantGroups);
            sampleReport.setRequiredKnowledgeGroups(requiredGroups);
            sampleReport.setReferenceAnswer(definitionJson.path("referenceAnswer").isTextual()
                    ? definitionJson.get("referenceAnswer").asText() : null);
            sampleReport.setSampleStatus(sample.getStatus());
            sampleReport.setActualRoute(actualRoute);
            sampleReport.setQueryExecuted(queryExecuted);
            sampleReport.setExecutionSucceeded(executionSucceeded);
            if (latestExecution != null) {
                sampleReport.setExecutionAttemptId(latestExecution.getId());
                sampleReport.setExecutionAttemptNo(latestExecution.getAttemptNo());
                sampleReport.setExecutionAttemptStatus(latestExecution.getStatus());
                sampleReport.setExecutionErrorCode(latestExecution.getErrorCode());
            }
            if (latestScoring != null) {
                sampleReport.setScoringAttemptStatus(latestScoring.getStatus());
                sampleReport.setScoringAttemptNo(latestScoring.getAttemptNo());
            }
            sampleReport.setScoringStatus(scoringStatus);
            sampleReport.setScoringReason(scoringReason);
            sampleReport.setFaithfulnessScore(faithfulnessScore);
            sampleReport.setScoringError(scoringError);
            sampleReport.setSql(actualSql);
            sampleReport.setSqlParameters(new ArrayList<>(actualParameters));
            sampleReport.setCalculation(answer == null ? null : answer.getCalculation());
            sampleReport.setMessage(answer == null ? null : answer.getMessage());
            sampleReport.setConditions(answer == null ? null : answer.getConditions());
            sampleReport.setSqlResult(answer == null ? null : answer.getSqlResult());
            if (answer != null) {
                sampleReport.setDurationMs(answer.getDurationMs());
            } else if (audit != null) {
                sampleReport.setDurationMs(audit.getDurationMs());
            }
            sampleReport.setAudit(audit);
            sampleReport.setReference(contract);
            sampleReport.setReferenceStatus(referenceStatus);
            sampleReport.setReferenceErrorCode(referenceErrorCode);
            sampleReport.setBaselineError(baselineError);
            sampleReport.setComparison(comparison);
            sampleReport.setAttempts(attemptViews(sampleAttempts, scoresByAttempt));
            sampleReport.setRetrievals(retrievalViews(latestExecution, relevantGroups, requiredGroups,
                    sourceResults, sourceViews));
            sampleReports.add(sampleReport);

            EvaluationBusinessSampleOutcome outcome = new EvaluationBusinessSampleOutcome();
            outcome.setCaseKey(definition.getCaseKey());
            outcome.setMode(run.getMode());
            outcome.setExpectedBehavior(definition.getExpectedBehavior());
            outcome.setActualRoute(actualRoute);
            outcome.setQueryExecuted(queryExecuted);
            outcome.setExecutionSucceeded(executionSucceeded);
            outcome.setSqlValidationPassed("SQL_GENERATED".equals(definition.getExpectedBehavior())
                    ? latestExecution != null && "COMPLETED".equals(latestExecution.getStatus())
                    && answer != null && "SQL_GENERATED".equals(answer.getStatus()) : null);
            outcome.setResultMatch(comparison == null ? null : comparison.getResultMatch());
            outcome.setConditionsMatch(comparison == null ? null : comparison.getConditionsMatch());
            outcome.setExplanationMatch(null);
            outcome.setBaselineError(baselineError);
            outcome.setScoringError(scoringError);
            outcome.setSampleStatus(sample.getStatus());
            outcomes.add(outcome);
        }
        EvaluationReportVO report = new EvaluationReportVO();
        report.setRun(runView);
        report.setStandard(standard);
        report.setContext(context);
        report.setSamples(sampleReports);
        EvaluationBusinessSummary business = businessMetrics.summarize(outcomes);
        report.setBusiness(business);
        report.setQualityStatus(business.getQualityStatus());
        report.getRun().setQualityStatus(business.getQualityStatus());
        EvaluationFaithfulnessSummaryVO faithfulness = new EvaluationFaithfulnessSummaryVO();
        faithfulness.setTotalSamples(sampleRows.size());
        faithfulness.setScoredSamples(scored);
        faithfulness.setNotApplicableSamples(notApplicable);
        faithfulness.setErrorSamples(scoreErrors);
        faithfulness.setMissingSamples(missingScores);
        if (scored > 0) {
            faithfulness.setAverageScore(scoreSum.divide(BigDecimal.valueOf(scored), 12, RoundingMode.HALF_UP));
        }
        if (!sampleRows.isEmpty()) {
            faithfulness.setCompletionRate(BigDecimal.valueOf(sampleRows.size() - missingScores)
                    .divide(BigDecimal.valueOf(sampleRows.size()), 12, RoundingMode.HALF_UP));
        }
        report.setFaithfulness(faithfulness);
        List<String> keys = new ArrayList<>(sourceViews.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            EvaluationRagSourceVO source = sourceViews.get(key);
            source.setSummary(ragMetrics.summarize(sourceResults.getOrDefault(key, List.of())));
            report.getRagSources().add(source);
        }
        report.setGeneratedAt(clock.instant());
        report.setFormula(DIMENSION_FORMULA);
        return report;
    }

    private EvaluationStandardVO standard(long versionId) {
        EvaluationDatasetVersion version = versions.findById(versionId);
        if (version == null) {
            throw EvaluationFailure.missing();
        }
        EvaluationStandardVO standard = new EvaluationStandardVO();
        standard.setVersionId(version.getId());
        standard.setDatasetId(version.getDatasetId());
        EvaluationDataset dataset = datasets.findById(version.getDatasetId());
        standard.setDatasetName(dataset == null ? null : dataset.getName());
        standard.setVersionNo(version.getVersionNo());
        standard.setSourceVersionId(version.getSourceVersionId());
        standard.setStatus(version.getStatus());
        standard.setRuleVersion(version.getRuleVersion());
        standard.setContentHash(version.getContentHash());
        standard.setChangeReason(version.getChangeReason());
        standard.setReviewedBy(version.getReviewedBy());
        standard.setReviewedAt(version.getReviewedAt());
        return standard;
    }

    private EvaluationReferenceContract contract(JsonNode definition) {
        JsonNode reference = definition.get("reference");
        if (reference == null || !reference.isObject()) {
            return null;
        }
        try {
            return EvaluationReferenceContract.from(reference);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private List<List<String>> groups(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isArray()) {
            return null;
        }
        if (node.isEmpty()) {
            return new ArrayList<>();
        }
        List<List<String>> groups = new ArrayList<>();
        for (JsonNode group : node) {
            if (!group.isArray()) {
                return null;
            }
            List<String> members = new ArrayList<>();
            for (JsonNode member : group) {
                members.add(member.asText());
            }
            groups.add(members);
        }
        return groups;
    }

    private EvaluationAttempt latest(List<EvaluationAttempt> attempts, String kind) {
        EvaluationAttempt selected = null;
        for (EvaluationAttempt attempt : attempts) {
            if (!kind.equals(attempt.getKind())) {
                continue;
            }
            if (selected == null || (attempt.getAttemptNo() != null
                    && (selected.getAttemptNo() == null || attempt.getAttemptNo() >= selected.getAttemptNo()))) {
                selected = attempt;
            }
        }
        return selected;
    }

    private EvaluationExecutionResult executionResult(EvaluationAttempt attempt) {
        if (attempt == null || attempt.getSnapshotJson() == null || attempt.getSnapshotJson().isBlank()) {
            return null;
        }
        try {
            return json.readValue(attempt.getSnapshotJson(), EvaluationExecutionResult.class);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private EvaluationScore latestScore(EvaluationAttempt scoringAttempt, Map<Long, List<EvaluationScore>> scoresByAttempt) {
        if (scoringAttempt == null) {
            return null;
        }
        List<EvaluationScore> rows = scoresByAttempt.getOrDefault(scoringAttempt.getId(), List.of());
        EvaluationScore selected = null;
        for (EvaluationScore row : rows) {
            if ("faithfulness".equals(row.getMetricId()) && "1".equals(row.getMetricVersion())) {
                return row;
            }
            if (selected == null) {
                selected = row;
            }
        }
        return selected;
    }

    private List<EvaluationAttemptVO> attemptViews(List<EvaluationAttempt> attempts,
            Map<Long, List<EvaluationScore>> scoresByAttempt) {
        List<EvaluationAttemptVO> result = new ArrayList<>();
        for (EvaluationAttempt attempt : attempts) {
            EvaluationAttemptVO view = new EvaluationAttemptVO();
            view.setId(attempt.getId());
            view.setKind(attempt.getKind());
            view.setAttemptNo(attempt.getAttemptNo());
            view.setStatus(attempt.getStatus());
            view.setErrorCode(attempt.getErrorCode());
            view.setCreatedAt(attempt.getCreatedAt());
            for (EvaluationScore score : scoresByAttempt.getOrDefault(attempt.getId(), List.of())) {
                EvaluationScoreVO scoreView = new EvaluationScoreVO();
                scoreView.setId(score.getId());
                scoreView.setMetricId(score.getMetricId());
                scoreView.setMetricVersion(score.getMetricVersion());
                scoreView.setStatus(score.getStatus());
                scoreView.setScore(score.getScore());
                scoreView.setReason(score.getReason());
                scoreView.setCreatedAt(score.getCreatedAt());
                if (score.getDetailsJson() != null && !score.getDetailsJson().isBlank()) {
                    try {
                        scoreView.setDetails(json.readTree(score.getDetailsJson()));
                    } catch (RuntimeException invalid) {
                        scoreView.setDetails(null);
                    }
                }
                view.getScores().add(scoreView);
            }
            result.add(view);
        }
        return result;
    }

    private List<EvaluationSampleRetrievalVO> retrievalViews(EvaluationAttempt execution,
            List<List<String>> relevantGroups, List<List<String>> requiredGroups,
            Map<String, List<EvaluationRagSampleResult>> sourceResults,
            Map<String, EvaluationRagSourceVO> sourceViews) {
        List<EvaluationSampleRetrievalVO> result = new ArrayList<>();
        if (execution == null) {
            return result;
        }
        Map<String, EvaluationSampleRetrievalVO> unique = new LinkedHashMap<>();
        for (EvaluationRetrievalRecord record : retrievals.forAttempt(execution.getId())) {
            EvaluationRetrievalTrace trace;
            try {
                trace = json.readValue(record.getEvidenceJson(), EvaluationRetrievalTrace.class);
            } catch (RuntimeException invalid) {
                continue;
            }
            String domain = trace.getDomain() == null ? "UNKNOWN" : trace.getDomain();
            String phase = trace.getPhase() == null ? "UNKNOWN" : trace.getPhase();
            String source = trace.getSource() == null ? "UNKNOWN" : trace.getSource();
            String key = domain + "|" + phase + "|" + source;
            if (unique.containsKey(key)) {
                continue;
            }
            EvaluationSampleRetrievalVO view = new EvaluationSampleRetrievalVO();
            view.setDomain(domain);
            view.setPhase(phase);
            view.setSource(source);
            view.setQuery(trace.getQuery());
            view.setRequestedK(trace.getRequestedK());
            view.setStatus(trace.getStatus());
            view.setErrorCode(trace.getErrorCode());
            EvaluationRagSampleResult metrics = ragMetrics.fromTrace(trace, relevantGroups, requiredGroups);
            view.setMetrics(metrics);
            if (trace.getHits() == null) {
                trace.setHits(new ArrayList<>());
            }
            for (EvaluationRetrievedHit hit : trace.getHits()) {
                EvaluationRetrievedHitVO hitView = new EvaluationRetrievedHitVO();
                hitView.setRank(hit.getRank());
                hitView.setEntryId(hit.getEntryId());
                hitView.setVersion(hit.getVersion());
                hitView.setScore(hit.getScore());hitView.setDistance(hit.getDistance());hitView.setSpaceId(hit.getSpaceId());
                hitView.setReason(hit.getReason());
                hitView.setKnowledgeType(hit.getKnowledgeType());
                hitView.setTitle(hit.getTitle());
                hitView.setTargetId(hit.getTargetId());
                view.getHits().add(hitView);
            }
            unique.put(key, view);
            sourceResults.computeIfAbsent(key, ignored -> new ArrayList<>()).add(metrics);
            if (!sourceViews.containsKey(key)) {
                EvaluationRagSourceVO sourceView = new EvaluationRagSourceVO();
                sourceView.setKey(key);
                sourceView.setDomain(domain);
                sourceView.setPhase(phase);
                sourceView.setSource(source);
                sourceView.setRequestedK(trace.getRequestedK());
                sourceViews.put(key, sourceView);
            }
        }
        result.addAll(unique.values());
        return result;
    }

    private EvaluationAuditVO audit(EvaluationAttempt execution, EvaluationRunContext context) {
        if (execution == null) {
            return null;
        }
        Map<String, Object> link = links.find(execution.getId());
        if (link == null) {
            return null;
        }
        EvaluationAuditVO view = new EvaluationAuditVO();
        view.setBaselineId(link == null ? null : text(link, "baseline_id", "baselineId"));
        view.setAgentRunId(text(link, "agent_run_id", "agentRunId"));
        view.setConversationId(number(link, "conversation_id", "conversationId"));
        view.setTurnId(number(link, "turn_id", "turnId"));
        if (view.getAgentRunId() == null || view.getAgentRunId().isBlank()) {
            return view;
        }
        try {
            EvaluationRuntimeService runtime = registry.runtime(context.getBaselineId());
            List<Map<String, Object>> rows = runtime.audits(view.getAgentRunId());
            if (rows.isEmpty()) {
                return view;
            }
            Map<String, Object> row = rows.getFirst();
            view.setNormalizedSql(value(row, "normalizedSql", "normalized_sql"));
            view.setValidationStatus(value(row, "validationStatus", "validation_status"));
            view.setErrorCode(value(row, "errorCode", "error_code"));
            view.setExecutedAt(instant(value(row, "executedAt", "executed_at")));
            view.setDurationMs(longNumber(value(row, "durationMs", "duration_ms")));
            view.setRowCount(intNumber(value(row, "rowCount", "row_count")));
            Object truncated = value(row, "truncated");
            if (truncated != null) {
                view.setTruncated(Boolean.parseBoolean(String.valueOf(truncated)) || "1".equals(String.valueOf(truncated)));
            }
            view.setModelId(value(row, "modelId", "model_id"));
            view.setPromptVersion(value(row, "promptVersion", "prompt_version"));
            Object parameters = value(row, "parameterJson", "parameter_json");
            if (parameters != null) {
                try {
                    JsonNode tree = json.readTree(String.valueOf(parameters));
                    if (tree != null && tree.isArray()) {
                        view.setParameters(json.readValue(String.valueOf(parameters), List.class));
                    }
                } catch (RuntimeException invalid) {
                    // 审计参数不可解析时保留空列表，不返回原始文本。
                }
            }
        } catch (RuntimeException unavailable) {
            return view;
        }
        return view;
    }

    private String text(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null) {
                return String.valueOf(value);
            }
        }
        return null;
    }

    private Long number(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value instanceof Number number) {
                return number.longValue();
            }
            if (value != null) {
                try {
                    return Long.valueOf(String.valueOf(value));
                } catch (NumberFormatException ignored) {
                    // 继续尝试其他别名。
                }
            }
        }
        return null;
    }

    private String value(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            if (map.containsKey(key) && map.get(key) != null) {
                return String.valueOf(map.get(key));
            }
        }
        return null;
    }

    private Instant instant(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException notInstant) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (RuntimeException notOffset) {
                try {
                    return LocalDateTime.parse(value.replace(' ', 'T')).toInstant(ZoneOffset.UTC);
                } catch (RuntimeException notLocal) {
                    return null;
                }
            }
        }
    }

    private Long longNumber(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private Integer intNumber(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private String actualRoute(AgentTurnVO answer, EvaluationRunSample sample, boolean retrievalOnly) {
        if (answer != null && answer.getStatus() != null) {
            return answer.getStatus();
        }
        if (retrievalOnly) {
            return "RETRIEVAL_ONLY";
        }
        if ("ERROR".equals(sample.getStatus())) {
            return "ERROR";
        }
        return sample.getStatus();
    }

    private EvaluationRun requireRun(long id) {
        EvaluationRun run = runs.findById(id);
        if (run == null) {
            throw EvaluationFailure.missing();
        }
        return run;
    }

    /** 模型可作为实验变量，距离/维度/算法/配置与隔离范围必须相同才可比较。 */
    private boolean compatibleSpaces(com.commerce.dataagent.domain.dto.VectorSpace left,com.commerce.dataagent.domain.dto.VectorSpace right) {
        return left!=null && right!=null && left.dimensions()==right.dimensions()
                && Objects.equals(left.backendVersion(),right.backendVersion()) && Objects.equals(left.metric(),right.metric())
                && Objects.equals(left.algorithm(),right.algorithm()) && Objects.equals(left.configDigest(),right.configDigest())
                && Objects.equals(left.namespace(),right.namespace()) && Objects.equals(left.kind(),right.kind());
    }

    private EvaluationReportComparisonVO compareReports(EvaluationReportVO base, EvaluationReportVO target) {
        EvaluationReportComparisonVO comparison = new EvaluationReportComparisonVO();
        comparison.setBase(base);
        comparison.setTarget(target);
        List<String> reasons = new ArrayList<>();
        if (!Objects.equals(base.getStandard().getVersionId(), target.getStandard().getVersionId())) {
            reasons.add("标准版本不同：新旧口径只并排查看，不计算自动差值。");
        }
        if (!Objects.equals(base.getContext().getDatasetHash(), target.getContext().getDatasetHash())) {
            reasons.add("标准内容摘要不同：不能视为同一标准集合。");
        }
        if (!caseKeys(base).equals(caseKeys(target))) {
            reasons.add("样本集合不同：不能直接计算同题差值。");
        }
        EvaluationRunContext engineLeft=base.getContext();EvaluationRunContext engineRight=target.getContext();
        if(engineLeft.getDatabaseEngine()==null || engineRight.getDatabaseEngine()==null
                || !Objects.equals(engineLeft.getDatabaseEngine(),engineRight.getDatabaseEngine())
                || !Objects.equals(engineLeft.getDatabaseVersion(),engineRight.getDatabaseVersion())
                || !Objects.equals(engineLeft.getDialect(),engineRight.getDialect())
                || !Objects.equals(engineLeft.getQueryContractVersion(),engineRight.getQueryContractVersion())
                || !Objects.equals(engineLeft.getSeedVersion(),engineRight.getSeedVersion())
                || !Objects.equals(engineLeft.getFactsSchema(),engineRight.getFactsSchema()) || !Objects.equals(engineLeft.getQuerySchema(),engineRight.getQuerySchema())
                || engineLeft.getKnowledgeSpace()==null || engineRight.getKnowledgeSpace()==null
                || engineLeft.getSchemaSpace()==null || engineRight.getSchemaSpace()==null
                || !compatibleSpaces(engineLeft.getKnowledgeSpace(),engineRight.getKnowledgeSpace())
                || !compatibleSpaces(engineLeft.getSchemaSpace(),engineRight.getSchemaSpace())) {
            reasons.add("数据库引擎、方言、种子或检索度量/算法/空间不兼容：只并排展示。");
        }
        if (!Objects.equals(base.getContext().getBaselineHash(), target.getContext().getBaselineHash())
                || !Objects.equals(base.getContext().getDataHash(), target.getContext().getDataHash())) {
            reasons.add("隔离数据快照不同：参考结果不可直接比较。");
        }
        if (!Objects.equals(base.getContext().getAsOf(), target.getContext().getAsOf())
                || !Objects.equals(base.getContext().getTimeZone(), target.getContext().getTimeZone())) {
            reasons.add("统计截止时刻或业务时区不同：区间口径不一致。");
        }
        if (!Objects.equals(base.getContext().getTopK(), target.getContext().getTopK())) {
            reasons.add("TopK 不同：召回指标分母口径不一致。");
        }
        if (!Objects.equals(base.getRun().getMode(), target.getRun().getMode())) {
            reasons.add("评测模式不同：仅检索与完整问数口径不可直接比较。");
        }
        if (!Objects.equals(base.getContext().getRuleVersion(), target.getContext().getRuleVersion())
                || !Objects.equals(base.getContext().getSchemaVersion(), target.getContext().getSchemaVersion())) {
            reasons.add("指标或结构口径版本不同：指标定义不一致。");
        }
        if (!Objects.equals(base.getContext().getJudgeConfigHash(), target.getContext().getJudgeConfigHash())
                || !Objects.equals(base.getContext().getJudgeEngineVersion(), target.getContext().getJudgeEngineVersion())
                || !Objects.equals(base.getContext().getJudgePromptVersion(), target.getContext().getJudgePromptVersion())) {
            reasons.add("评分器评判配置不兼容：Faithfulness 差值不可作为同口径变化。");
        }
        comparison.setIncompatibilityReasons(reasons);
        comparison.setComparable(reasons.isEmpty());
        addExperimentalChange(comparison.getExperimentalChanges(), "被测模型",
                base.getContext().getModelId(), target.getContext().getModelId());
        addExperimentalChange(comparison.getExperimentalChanges(), "生成提示版本",
                base.getContext().getPromptVersion(), target.getContext().getPromptVersion());
        addExperimentalChange(comparison.getExperimentalChanges(), "Embedding 模型",
                base.getContext().getEmbeddingId(), target.getContext().getEmbeddingId());
        addExperimentalChange(comparison.getExperimentalChanges(), "Embedding 维度",
                base.getContext().getEmbeddingDimensions(), target.getContext().getEmbeddingDimensions());
        addExperimentalChange(comparison.getExperimentalChanges(), "知识索引版本",
                base.getContext().getKnowledgeIndexVersion(), target.getContext().getKnowledgeIndexVersion());
        if (comparison.getComparable()) {
            comparison.getMetricDeltas().addAll(metricDeltas(base, target));
        }
        Map<String, EvaluationSampleReportVO> baseSamples = byCaseKey(base);
        Map<String, EvaluationSampleReportVO> targetSamples = byCaseKey(target);
        LinkedHashSet<String> keys = new LinkedHashSet<>(baseSamples.keySet());
        keys.addAll(targetSamples.keySet());
        for (String key : keys) {
            EvaluationSampleReportVO left = baseSamples.get(key);
            EvaluationSampleReportVO right = targetSamples.get(key);
            EvaluationSampleComparisonVO sample = new EvaluationSampleComparisonVO();
            sample.setCaseKey(key);
            sample.setQuestion(left != null ? left.getQuestion() : right == null ? null : right.getQuestion());
            sample.setBase(left);
            sample.setTarget(right);
            if (comparison.getComparable()) {
                sample.getDeltas().addAll(sampleDeltas(left, right));
            }
            comparison.getSamples().add(sample);
        }
        return comparison;
    }

    private List<EvaluationMetricDeltaVO> metricDeltas(EvaluationReportVO base, EvaluationReportVO target) {
        List<EvaluationMetricDeltaVO> result = new ArrayList<>();
        result.add(delta("business.executionSuccessRate", "执行成功率",
                base.getBusiness().getExecutionSuccessRate(), target.getBusiness().getExecutionSuccessRate(),
                base.getBusiness().getQueryExpectedCount(), target.getBusiness().getQueryExpectedCount()));
        result.add(delta("business.resultAccuracyRate", "结果正确率",
                base.getBusiness().getResultAccuracyRate(), target.getBusiness().getResultAccuracyRate(),
                base.getBusiness().getQueryExpectedCount(), target.getBusiness().getQueryExpectedCount()));
        result.add(delta("business.endToEndPassRate", "端到端通过率",
                base.getBusiness().getEndToEndPassRate(), target.getBusiness().getEndToEndPassRate(),
                base.getBusiness().getTotalSamples(), target.getBusiness().getTotalSamples()));
        result.add(delta("faithfulness.averageScore", "平均 Faithfulness",
                base.getFaithfulness().getAverageScore(), target.getFaithfulness().getAverageScore(),
                base.getFaithfulness().getScoredSamples(), target.getFaithfulness().getScoredSamples()));
        result.add(delta("faithfulness.completionRate", "评分完成率",
                base.getFaithfulness().getCompletionRate(), target.getFaithfulness().getCompletionRate(),
                base.getFaithfulness().getTotalSamples(), target.getFaithfulness().getTotalSamples()));
        Map<String, EvaluationRagSourceVO> sources = new LinkedHashMap<>();
        for (EvaluationRagSourceVO source : base.getRagSources()) {
            sources.put(source.getKey(), source);
        }
        for (EvaluationRagSourceVO source : target.getRagSources()) {
            sources.putIfAbsent(source.getKey(), source);
        }
        Map<String, EvaluationRagSourceVO> targetSources = new HashMap<>();
        for (EvaluationRagSourceVO source : target.getRagSources()) {
            targetSources.put(source.getKey(), source);
        }
        List<String> ordered = new ArrayList<>(sources.keySet());
        Collections.sort(ordered);
        for (String key : ordered) {
            EvaluationRagSourceVO left = sources.get(key);
            EvaluationRagSourceVO right = targetSources.get(key);
            String labelPrefix = key;
            addSourceDeltas(result, left, right, labelPrefix, "recall", "Recall@K",
                    left == null ? null : left.getSummary().getRecall(), right == null ? null : right.getSummary().getRecall());
            addSourceDeltas(result, left, right, labelPrefix, "precision", "Precision@K",
                    left == null ? null : left.getSummary().getPrecision(), right == null ? null : right.getSummary().getPrecision());
            addSourceDeltas(result, left, right, labelPrefix, "mrr", "MRR@K",
                    left == null ? null : left.getSummary().getMrr(), right == null ? null : right.getSummary().getMrr());
            EvaluationRagMetricStats leftComplete = left == null ? null : left.getSummary().getRequiredCompleteness();
            EvaluationRagMetricStats rightComplete = right == null ? null : right.getSummary().getRequiredCompleteness();
            result.add(delta("rag:" + key + ":requiredCompleteness", labelPrefix + " 必需知识齐全率",
                    leftComplete == null ? null : leftComplete.getValue(),
                    rightComplete == null ? null : rightComplete.getValue(),
                    leftComplete == null ? null : leftComplete.getApplicableCount(),
                    rightComplete == null ? null : rightComplete.getApplicableCount()));
        }
        return result;
    }

    private void addSourceDeltas(List<EvaluationMetricDeltaVO> result, EvaluationRagSourceVO left,
            EvaluationRagSourceVO right, String sourceKey, String metricKey, String label,
            EvaluationRagMetricStats leftStats, EvaluationRagMetricStats rightStats) {
        result.add(delta("rag:" + sourceKey + ":" + metricKey, sourceKey + " " + label,
                leftStats == null ? null : leftStats.getValue(), rightStats == null ? null : rightStats.getValue(),
                leftStats == null ? null : leftStats.getApplicableCount(),
                rightStats == null ? null : rightStats.getApplicableCount()));
    }

    private EvaluationMetricDeltaVO delta(String key, String label, BigDecimal base, BigDecimal target,
            Integer baseCount, Integer targetCount) {
        EvaluationMetricDeltaVO delta = new EvaluationMetricDeltaVO();
        delta.setKey(key);
        delta.setLabel(label);
        delta.setBaseValue(base);
        delta.setTargetValue(target);
        delta.setBaseApplicableCount(baseCount);
        delta.setTargetApplicableCount(targetCount);
        if (base != null && target != null) {
            delta.setDelta(target.subtract(base));
        }
        return delta;
    }

    private List<EvaluationMetricDeltaVO> sampleDeltas(EvaluationSampleReportVO base, EvaluationSampleReportVO target) {
        List<EvaluationMetricDeltaVO> result = new ArrayList<>();
        if (base == null || target == null) {
            return result;
        }
        result.add(delta("faithfulness", "Faithfulness",
                base.getFaithfulnessScore(), target.getFaithfulnessScore(),
                base.getFaithfulnessScore() == null ? 0 : 1,
                target.getFaithfulnessScore() == null ? 0 : 1));
        Map<String, EvaluationRagSampleResult> left = retrievalMetrics(base);
        Map<String, EvaluationRagSampleResult> right = retrievalMetrics(target);
        LinkedHashSet<String> keys = new LinkedHashSet<>(left.keySet());
        keys.addAll(right.keySet());
        for (String key : keys) {
            EvaluationRagSampleResult leftResult = left.get(key);
            EvaluationRagSampleResult rightResult = right.get(key);
            result.add(sampleMetricDelta(key, "recall", "Recall@K",
                    leftResult == null ? null : leftResult.getRecall(), rightResult == null ? null : rightResult.getRecall()));
            result.add(sampleMetricDelta(key, "precision", "Precision@K",
                    leftResult == null ? null : leftResult.getPrecision(), rightResult == null ? null : rightResult.getPrecision()));
            result.add(sampleMetricDelta(key, "mrr", "MRR@K",
                    leftResult == null ? null : leftResult.getMrr(), rightResult == null ? null : rightResult.getMrr()));
            result.add(sampleMetricDelta(key, "requiredComplete", "必需知识齐全",
                    leftResult == null || leftResult.getRequiredComplete() == null ? null
                            : leftResult.getRequiredComplete() ? BigDecimal.ONE : BigDecimal.ZERO,
                    rightResult == null || rightResult.getRequiredComplete() == null ? null
                            : rightResult.getRequiredComplete() ? BigDecimal.ONE : BigDecimal.ZERO));
        }
        return result;
    }

    private EvaluationMetricDeltaVO sampleMetricDelta(String sourceKey, String metric, String label,
            BigDecimal base, BigDecimal target) {
        EvaluationMetricDeltaVO delta = new EvaluationMetricDeltaVO();
        delta.setKey("rag:" + sourceKey + ":" + metric);
        delta.setLabel(sourceKey + " " + label);
        delta.setBaseValue(base);
        delta.setTargetValue(target);
        delta.setBaseApplicableCount(base == null ? 0 : 1);
        delta.setTargetApplicableCount(target == null ? 0 : 1);
        if (base != null && target != null) {
            delta.setDelta(target.subtract(base));
        }
        return delta;
    }

    private Map<String, EvaluationRagSampleResult> retrievalMetrics(EvaluationSampleReportVO sample) {
        Map<String, EvaluationRagSampleResult> result = new LinkedHashMap<>();
        for (EvaluationSampleRetrievalVO retrieval : sample.getRetrievals()) {
            String key = retrieval.getDomain() + "|" + retrieval.getPhase() + "|" + retrieval.getSource();
            result.put(key, retrieval.getMetrics());
        }
        return result;
    }

    private Set<String> caseKeys(EvaluationReportVO report) {
        Set<String> keys = new LinkedHashSet<>();
        for (EvaluationSampleReportVO sample : report.getSamples()) {
            keys.add(sample.getCaseKey());
        }
        return keys;
    }

    private Map<String, EvaluationSampleReportVO> byCaseKey(EvaluationReportVO report) {
        Map<String, EvaluationSampleReportVO> result = new LinkedHashMap<>();
        for (EvaluationSampleReportVO sample : report.getSamples()) {
            result.put(sample.getCaseKey(), sample);
        }
        return result;
    }

    private void addExperimentalChange(List<String> changes, String label, Object base, Object target) {
        if (!Objects.equals(base, target)) {
            changes.add(label + "：" + String.valueOf(base) + " → " + String.valueOf(target));
        }
    }
}
