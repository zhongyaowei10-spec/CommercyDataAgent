package com.commerce.dataagent.domain.rule.evaluation;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import java.util.Set;

/** 冻结配置不完整时拒绝执行，不隐式回落线上配置。 */
public final class EvaluationRunRules {
    public void validate(EvaluationRunContext context) {
        if (context == null || !"Asia/Shanghai".equals(context.getTimeZone()) || context.getDatasetVersionId() == null || context.getAsOf() == null
                || context.getTopK() == null || context.getTopK() < 1 || context.getTopK() > 20
                || context.getEmbeddingDimensions() == null || context.getEmbeddingDimensions() < 1) {
            throw new IllegalArgumentException("评测配置不完整。");
        }
        if (!"POSTGRESQL".equals(context.getDatabaseEngine()) || !"POSTGRESQL".equals(context.getDialect())
                || !"PG-SQL-1".equals(context.getQueryContractVersion()) || context.getDatabaseVersion()==null
                || context.getDatabase()==null || context.getFactsSchema()==null || context.getQuerySchema()==null
                || context.getSeedVersion()==null || context.getKnowledgeSpace()==null || context.getSchemaSpace()==null) {
            throw new IllegalArgumentException("PG评测引擎、基线或检索空间身份未冻结。");
        }
        for (String hash : new String[]{context.getDatasetHash(), context.getBaselineHash(), context.getDataHash()}) {
            if (hash == null || !hash.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("评测摘要无效。");
            }
        }
        for (String value : new String[]{context.getBaselineId(), context.getRuleVersion(), context.getSchemaVersion(),
                context.getKnowledgeIndexVersion(), context.getEmbeddingId(), context.getModelId(), context.getPromptVersion(),
                context.getKnowledgeSpaceId(), context.getSchemaSpaceId(),context.getDatabaseVersion(),context.getDatabase(),
                context.getFactsSchema(),context.getQuerySchema(),context.getSeedVersion()}) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("评测身份缺失。");
            }
        }
        if(!context.getKnowledgeSpaceId().equals(context.getKnowledgeSpace().id())
                || !context.getSchemaSpaceId().equals(context.getSchemaSpace().id())
                || context.getEmbeddingDimensions()!=context.getKnowledgeSpace().dimensions()
                || context.getEmbeddingDimensions()!=context.getSchemaSpace().dimensions()
                || !context.getEmbeddingId().equals(context.getKnowledgeSpace().modelId())
                || !context.getEmbeddingId().equals(context.getSchemaSpace().modelId())) {
            throw new IllegalArgumentException("冻结检索空间与模型身份不一致。");
        }
        if (!Set.of("RETRIEVAL_ONLY", "FULL_AGENT").contains(String.valueOf(context.getMode()))) {
            throw new IllegalArgumentException("评测模式无效。");
        }
        if (context.getJudgeConfigId() != null || context.getJudgeConfigHash() != null) {
            if (context.getJudgeConfigId() == null || context.getJudgeConfigId().isBlank()
                    || context.getJudgeConfigHash() == null
                    || !context.getJudgeConfigHash().matches("[a-f0-9]{64}")
                    || context.getJudgeEngineVersion() == null || context.getJudgeEngineVersion().isBlank()
                    || context.getJudgePromptVersion() == null || context.getJudgePromptVersion().isBlank()) {
                throw new IllegalArgumentException("评判配置冻结信息无效。");
            }
        }
    }
}
