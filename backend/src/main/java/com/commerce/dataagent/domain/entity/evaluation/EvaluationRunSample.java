package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;

/** 评测RunSample单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationRunSample {
    private Long id;
    private Long runId;
    private Long datasetVersionId;
    private Long caseId;
    private String status;
    private Instant createdAt;
}
