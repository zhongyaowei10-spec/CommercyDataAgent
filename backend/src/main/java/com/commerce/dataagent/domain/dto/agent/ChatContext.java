package com.commerce.dataagent.domain.dto.agent;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
public class ChatContext {
    private int protocolVersion = 1;
    private List<ChatMessage> messages = new ArrayList<>();
    private AgentConditions confirmed = new AgentConditions();
    private AgentConditions pendingConditions;
    private OutputPreference pendingPreference;
    private java.time.Instant asOf;
    private long remainingMillis = 45000;
}
