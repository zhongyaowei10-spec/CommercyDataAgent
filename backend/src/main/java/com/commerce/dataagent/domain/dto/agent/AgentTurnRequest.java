package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 单轮问数请求；文本解析结果仍需经过业务规则校验。 */
@Getter
@Setter
public class AgentTurnRequest {
    /** 用户当前轮次提交的自然语言问题。 */
    private String question;
    @tools.jackson.databind.annotation.JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean returnSql;
    @tools.jackson.databind.annotation.JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean returnQueryResult;
}
