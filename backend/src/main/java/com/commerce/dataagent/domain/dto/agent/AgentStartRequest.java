package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 创建问数会话的初始条件，缺失条件在后续对话中补充。 */
@Getter
@Setter
public class AgentStartRequest {
    private String mode = "METRIC";
    private AgentConditions initialConditions;
}
