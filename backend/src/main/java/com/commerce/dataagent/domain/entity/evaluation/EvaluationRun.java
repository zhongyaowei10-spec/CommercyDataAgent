package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;

/** 评测Run单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationRun {
    private Long id;
    private Long datasetVersionId;
    private String mode;
    private String status;
    private String qualityStatus;
    private String baselineId;
    private String baselineHash;
    private Instant asOf;
    private String configJson;
    private String requestedBy;
    private String claimToken;
    private Instant leaseUntil;
    private String traceId;
    private Instant createdAt;
}
