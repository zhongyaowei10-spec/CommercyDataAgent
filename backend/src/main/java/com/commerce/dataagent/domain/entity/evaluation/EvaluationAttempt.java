package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;

/** 评测Attempt单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationAttempt {
    private Long id;
    private Long runId;
    private Long sampleId;
    private String kind;
    private Integer attemptNo;
    private String status;
    private String snapshotJson;
    private String errorCode;
    private String traceId;
    private Instant createdAt;
}
