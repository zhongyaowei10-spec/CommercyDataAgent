package com.commerce.dataagent.domain.dto.evaluation;

import java.time.Instant;
import lombok.Data;

/** 管理员创建评测任务的输入；数据源与评判配置均由服务端注册配置决定。 */
@Data
public class EvaluationRunStartRequest {
    private Long datasetVersionId;
    private String baselineId;
    private String baselineHash;
    private Instant asOf;
    private Integer topK;
    private String mode;
}
