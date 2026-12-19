package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;

/** 评测RetrievalRecord单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationRetrievalRecord {
    private Long id;
    private Long runId;
    private Long sampleId;
    private Long attemptId;
    private Integer sequenceNo;
    private String phase;
    private String source;
    private Integer requestedK;
    private String evidenceJson;
    private Instant createdAt;
}
