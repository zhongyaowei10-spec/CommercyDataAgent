package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 创建问数会话的初始条件，缺失条件在后续对话中补充。 */
@Getter
@Setter
public class AgentStartRequest {
    /** 旧客户端模式字段，仅保留存储兼容；新轮统一按 ChatAgent 意图路由。 */
    private String mode = "METRIC";
    /** 从看板等入口带入的新会话初始条件，不继承其他会话。 */
    private AgentConditions initialConditions;
}
