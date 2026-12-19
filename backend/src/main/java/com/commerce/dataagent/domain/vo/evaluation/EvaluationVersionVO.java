package com.commerce.dataagent.domain.vo.evaluation;

import java.time.Instant;
import java.util.List;
import lombok.Data;

@Data
public class EvaluationVersionVO {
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
    private List<EvaluationCaseVO> cases;
}
