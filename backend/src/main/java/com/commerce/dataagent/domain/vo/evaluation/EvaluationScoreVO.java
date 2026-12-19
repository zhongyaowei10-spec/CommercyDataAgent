package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import java.time.Instant;
import lombok.Data;
import tools.jackson.databind.JsonNode;

/** 单次评分记录，details 保留 Worker 声明支持依据与冻结评判配置摘要。 */
@Data
public class EvaluationScoreVO {
    private Long id;
    private String metricId;
    private String metricVersion;
    private String status;
    private BigDecimal score;
    private String reason;
    private JsonNode details;
    private Instant createdAt;
}
