package com.commerce.dataagent.domain.dto.evaluation;
import lombok.Data;

/** 审核或复制以管理员已读到的摘要为前置条件。 */
@Data
public class EvaluationVersionActionRequest {
    private String expectedHash;
    private String ruleVersion;
    private String changeReason;
}
