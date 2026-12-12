package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 单轮问数请求；文本解析结果仍需经过业务规则校验。 */
@Getter
@Setter
public class AgentTurnRequest {
    private String question;
}
