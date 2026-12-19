package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;

/** 评测DatasetVersion单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationDatasetVersion {
    private Long id;
    private Long datasetId;
    private Integer versionNo;
    private Long sourceVersionId;
    private String status;
    private String ruleVersion;
    private String contentHash;
    private String changeReason;
    private String reviewedBy;
    private Instant reviewedAt;
    private Instant createdAt;
}
