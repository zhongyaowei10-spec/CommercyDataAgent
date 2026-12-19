package com.commerce.dataagent.domain.vo.evaluation;

import java.time.Instant;
import lombok.Data;

/** 评测任务摘要与进度，不暴露连接信息或内部领取令牌。 */
@Data
public class EvaluationRunVO {
    private Long id;
    private Long datasetVersionId;
    private String mode;
    private String status;
    private String qualityStatus;
    private String baselineId;
    private String baselineHash;
    private Instant asOf;
    private String requestedBy;
    private Instant createdAt;
    private String ruleVersion;
    private String knowledgeIndexVersion;
    private String modelId;
    private Integer topK;
    private String judgeConfigId;
    private String judgeConfigHash;
    private String judgeEngineVersion;
    private String judgePromptVersion;
    private String judgeModel;
    private EvaluationRunProgressVO progress;
}
