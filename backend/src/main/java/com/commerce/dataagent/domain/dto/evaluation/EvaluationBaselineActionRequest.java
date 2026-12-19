package com.commerce.dataagent.domain.dto.evaluation;
import lombok.Data;

/** 管理员仅提交服务端已声明基线的摘要或规则版本，不能提交连接配置。 */
@Data
public class EvaluationBaselineActionRequest {
    private String expectedHash;
    private String ruleVersion;
}
