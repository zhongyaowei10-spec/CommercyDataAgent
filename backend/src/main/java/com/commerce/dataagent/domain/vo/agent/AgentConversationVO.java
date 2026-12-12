package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 问数会话视图，包含已确认条件和按历史快照返回的轮次。 */
@Getter
@Setter
public class AgentConversationVO {
    /** 问数模式：METRIC 使用固定指标，SQL 使用受控 SQL 查询。 */
    private String mode = "METRIC";
    /** 当前用户可访问的会话标识。 */
    private Long id;
    /** 该记录的创建 UTC 时刻。 */
    private java.time.Instant createdAt;
    /** 固定指标模式已确认的条件；SQL 会话可保留看板入口带入的条件。 */
    private AgentConditionsVO confirmed;
    /** 会话的历史轮次快照，按时间先后展示。 */
    private java.util.List<AgentTurnVO> turns = new java.util.ArrayList<>();
}
