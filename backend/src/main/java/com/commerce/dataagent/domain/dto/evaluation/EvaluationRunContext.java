package com.commerce.dataagent.domain.dto.evaluation;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 图内冻结身份，不包含凭据、参考 SQL 或标准答案。 */
@Data
public class EvaluationRunContext {
    private Long datasetVersionId;
    private String datasetHash;
    private String baselineId;
    private String baselineHash;
    private String dataHash;
    private String ruleVersion;
    private String schemaVersion;
    private String knowledgeIndexVersion;
    private String embeddingId;
    private Integer embeddingDimensions;
    private String modelId;
    private String promptVersion;
    /** 冻结的评判配置身份、摘要与引擎/提示版本，重评分沿用同一配置。 */
    private String judgeConfigId;
    private String judgeConfigHash;
    private String judgeEngineVersion;
    private String judgePromptVersion;
    private String judgeModel;
    private String knowledgeCollection;
    private String schemaCollection;
    private Instant asOf;
    private String timeZone;
    private Integer topK;
    private String mode;
    private List<EvaluationRetrievalTrace> retrievals = new ArrayList<>();
}
