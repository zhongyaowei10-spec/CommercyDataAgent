package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;
import java.math.BigDecimal;

/** 评测Score单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationScore {
    private Long id;
    private Long runId;
    private Long sampleId;
    private Long attemptId;
    private String metricId;
    private String metricVersion;
    private String status;
    private BigDecimal score;
    private String reason;
    private String detailsJson;
    private Instant createdAt;
}
