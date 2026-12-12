package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 问数会话视图，包含已确认条件和按历史快照返回的轮次。 */
@Getter
@Setter
public class AgentConversationVO {
    private String mode = "METRIC";
    private Long id;
    private java.time.Instant createdAt;
    private AgentConditionsVO confirmed;
    private java.util.List<AgentTurnVO> turns = new java.util.ArrayList<>();
}
