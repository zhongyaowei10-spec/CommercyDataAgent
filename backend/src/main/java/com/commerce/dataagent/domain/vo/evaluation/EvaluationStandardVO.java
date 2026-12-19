package com.commerce.dataagent.domain.vo.evaluation;

import java.time.Instant;
import lombok.Data;

/** 报告引用的评测标准审核信息，保留旧口径与历史版本追溯。 */
@Data
public class EvaluationStandardVO {
    private Long versionId;
    private Long datasetId;
    private String datasetName;
    private Integer versionNo;
    private Long sourceVersionId;
    private String status;
    private String ruleVersion;
    private String contentHash;
    private String changeReason;
    private String reviewedBy;
    private Instant reviewedAt;
}
