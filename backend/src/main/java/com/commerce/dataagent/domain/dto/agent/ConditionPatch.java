package com.commerce.dataagent.domain.dto.agent;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
public class ConditionPatch {
    private AgentIntentCandidate values = new AgentIntentCandidate();
    private List<String> changedFields = new ArrayList<>();
    private List<String> clearedFields = new ArrayList<>();
    private List<com.commerce.dataagent.domain.dto.sql.SqlTaskFilter> filters = new ArrayList<>();
    private boolean newTopic;
}
