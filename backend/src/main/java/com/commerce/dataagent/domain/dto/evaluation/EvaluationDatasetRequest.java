package com.commerce.dataagent.domain.dto.evaluation;

import lombok.Data;

/** 新建评测集或复制版本的显式口径信息。 */
@Data
public class EvaluationDatasetRequest {
    private String name;
    private String ruleVersion;
    private String changeReason;
}
