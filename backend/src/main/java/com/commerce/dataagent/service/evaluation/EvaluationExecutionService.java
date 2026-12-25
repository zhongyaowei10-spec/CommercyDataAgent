package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationExecutionResult;
import com.commerce.dataagent.mapper.evaluation.*;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 两种评测模式的同步执行用例，后续任务调度器复用此入口。 */
@Service
public class EvaluationExecutionService {
    private final EvaluationBaselineRegistryService registry;
    private final EvaluationDatasetVersionMapper versions;
    private final EvaluationCaseMapper cases;
    private final EvaluationRunMapper runs;
    private final EvaluationRunSampleMapper samples;
    private final EvaluationAttemptMapper attempts;
    private final EvaluationExecutionPersistenceService persistence;
    private final JsonMapper json = JsonMapper.builder()
            .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    public EvaluationExecutionService(EvaluationBaselineRegistryService registry, EvaluationDatasetVersionMapper versions,
            EvaluationCaseMapper cases, EvaluationRunMapper runs, EvaluationRunSampleMapper samples,
            EvaluationAttemptMapper attempts, EvaluationExecutionPersistenceService persistence) {
        this.registry=registry;this.versions=versions;this.cases=cases;this.runs=runs;
        this.samples=samples;this.attempts=attempts;this.persistence=persistence;
    }

    public EvaluationRunContext prepare(long versionId,String alias,String baselineHash,Instant asOf,int k,String mode) {
        KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion version = versions.findById(versionId);
        if (version == null || !"PUBLISHED".equals(version.getStatus())) { throw new IllegalArgumentException("只评测已审核标准。"); }
        return registry.freeze(alias,baselineHash,versionId,version.getContentHash(),version.getRuleVersion(),asOf,k,mode);
    }

    public EvaluationExecutionResult execute(long runId,long sampleId,long attemptId) {
        KnowledgePermissions.requireAdmin();
        return executeInternal(runId,sampleId,attemptId);
    }

    /** 后台评测线程已由任务服务绑定发起管理员身份，此处不重复读取 HTTP 会话上下文。 */
    EvaluationExecutionResult executeInternal(long runId,long sampleId,long attemptId) {
        com.commerce.dataagent.integration.observability.ObservationContext.ObservationScope scope =
                com.commerce.dataagent.integration.observability.ObservationContext.openRoot(Map.of(
                        "evaluationRunId", String.valueOf(runId),
                        "sampleId", String.valueOf(sampleId),
                        "attemptId", String.valueOf(attemptId)));
        try {
        return executeWithScope(runId, sampleId, attemptId);
        } finally {
            scope.close();
        }
    }

    private EvaluationExecutionResult executeWithScope(long runId,long sampleId,long attemptId) {
        EvaluationRun run = runs.findById(runId);
        EvaluationRunSample sample = samples.findById(sampleId);
        EvaluationAttempt attempt = attempts.findById(attemptId);
        if (run == null || sample == null || attempt == null || !sample.getRunId().equals(runId)
                || !attempt.getRunId().equals(runId) || !attempt.getSampleId().equals(sampleId)
                || !"EXECUTION".equals(attempt.getKind())) {
            throw new IllegalArgumentException("评测任务、样本与尝试不匹配。");
        }
        if ("COMPLETED".equals(attempt.getStatus())) {
            return json.readValue(attempt.getSnapshotJson(),EvaluationExecutionResult.class);
        }
        EvaluationRunContext context = json.readValue(run.getConfigJson(),EvaluationRunContext.class);
        new com.commerce.dataagent.domain.rule.evaluation.EvaluationRunRules().validate(context);
        if (!context.getRetrievals().isEmpty() || !run.getDatasetVersionId().equals(sample.getDatasetVersionId())
                || !run.getDatasetVersionId().equals(context.getDatasetVersionId())
                || !run.getMode().equals(context.getMode()) || !run.getAsOf().equals(context.getAsOf())
                || !run.getBaselineId().equals(context.getBaselineId()) || !run.getBaselineHash().equals(context.getBaselineHash())) {
            throw new IllegalArgumentException("评测配置关联不符。");
        }
        EvaluationDatasetVersion version = versions.findById(run.getDatasetVersionId());
        EvaluationCase selected = cases.findById(sample.getCaseId());
        if (version == null || selected == null || !"PUBLISHED".equals(version.getStatus())
                || !selected.getDatasetVersionId().equals(version.getId())
                || !version.getContentHash().equals(context.getDatasetHash())
                || !version.getRuleVersion().equals(context.getRuleVersion())) {
            throw new IllegalArgumentException("标准版本已变化。");
        }
        JsonNode definition = json.readTree(selected.getDefinitionJson());
        if (definition.has("baseline") && (!context.getBaselineId().equals(definition.at("/baseline/id").asText())
                || !context.getBaselineHash().equals(definition.at("/baseline/hash").asText())
                || !context.getAsOf().equals(Instant.parse(definition.at("/baseline/asOf").asText()))
                || !context.getTimeZone().equals(definition.at("/baseline/timeZone").asText()))) {
            throw new IllegalArgumentException("样本基线或截止时刻不符。");
        }
        if (!context.getRuleVersion().equals(definition.path("knowledgeVersion").asText())
                || definition.has("schemaVersion") && !context.getSchemaVersion().equals(definition.get("schemaVersion").asText())) {
            throw new IllegalArgumentException("样本知识或结构版本不符。");
        }
        if (selected.getQuestion().length()>1000) { throw new IllegalArgumentException("问题超过 Agent 实际接口上限。"); }
        persistence.claimInternal(runId,sampleId,attemptId);
        try {
            registry.verify(context);
            EvaluationRuntimeService runtime = registry.runtime(context.getBaselineId());
            EvaluationExecutionResult result;
            if ("RETRIEVAL_ONLY".equals(context.getMode())) {
                AgentRunState probe = new AgentRunState();
                probe.setQuestion(selected.getQuestion());probe.setReleaseVersion(context.getRuleVersion());
                probe.setTrial(true);probe.setEvaluationContext(context);
                runtime.knowledge.recall(probe);
                runtime.indexes.recall(runtime.catalogs.snapshot(context.getRuleVersion()),selected.getQuestion(),context);
                if (probe.getRetrievalFailed()) { throw new IllegalStateException("检索失败。"); }
                persistence.linkInternal(runId,sampleId,attemptId,context.getBaselineId(),null,null,null);
                result = new EvaluationExecutionResult("RETRIEVAL_ONLY",null,context.getRetrievals().size(),List.of(),0,0,0);
                registry.verify(context);
                persistence.completeInternal(runId,sampleId,attemptId,result,context.getRetrievals(),null);
            } else {
                AgentTurnRequest request = new AgentTurnRequest();request.setQuestion(selected.getQuestion());
                JsonNode preference = definition.get("outputPreference");
                if (preference != null) {
                    request.setReturnSql(preference.get("returnSql").asBoolean());
                    request.setReturnQueryResult(preference.get("returnQueryResult").asBoolean());
                }
                AgentRunState completed = runtime.invoke(selected.getQuestion(),request,context,state ->
                        persistence.linkInternal(runId,sampleId,attemptId,context.getBaselineId(),state.getRunId(),state.getConversationId(),null));
                result = new EvaluationExecutionResult("FULL_AGENT",runtime.answer(completed),context.getRetrievals().size(),
                        List.copyOf(completed.getPath()),completed.getSqlLoopState().getModelCallCount(),
                        completed.getSqlLoopState().getToolCallCount(),completed.getSqlLoopState().getRepairCount());
                registry.verify(context);
                persistence.completeInternal(runId,sampleId,attemptId,result,context.getRetrievals(),completed.getTurnId());
            }
            return result;
        } catch (RuntimeException failure) {
            persistence.failInternal(runId,sampleId,attemptId,context.getRetrievals());
            throw new IllegalStateException("隔离评测执行失败，请检查基线与依赖状态。");
        }
    }
}
