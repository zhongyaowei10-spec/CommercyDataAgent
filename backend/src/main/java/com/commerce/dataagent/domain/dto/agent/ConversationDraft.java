package com.commerce.dataagent.domain.dto.agent;
import lombok.Data;
/** 未完成业务任务的条件和输出偏好，独立于整个会话默认值。 */
@Data
public class ConversationDraft {
    private int protocolVersion=1;
    private AgentConditions conditions;
    private OutputPreference preference;
}
