package com.commerce.dataagent.domain.rule.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import tools.jackson.databind.json.JsonMapper;

class ChatProtocolRulesTest {
    @Test void rejectsMissingAndConflictingFields() {
        ChatIntentResult result = new ChatIntentResult();
        assertThrows(IllegalArgumentException.class, () -> ChatProtocolRules.validate(result));
        result.setProtocolVersion(1); result.setIntent(ChatIntent.CHAT); result.setAction(ChatAction.QUERY);
        result.setQuestion("你好"); result.setTextOutputPreference(TextOutputPreference.AUTO);
        assertThrows(IllegalArgumentException.class, () -> ChatProtocolRules.validate(result));
        result.setAction(ChatAction.CHAT);
        assertDoesNotThrow(() -> ChatProtocolRules.validate(result));
        result.setProtocolVersion(2);
        assertThrows(IllegalArgumentException.class, () -> ChatProtocolRules.validate(result));
    }
    @Test void requestRejectsCoercedBooleans() {
        JsonMapper json = JsonMapper.builder().build();
        assertThrows(RuntimeException.class, () -> json.readValue("{\"question\":\"你好\",\"returnSql\":\"true\",\"returnQueryResult\":false}", AgentTurnRequest.class));
        assertThrows(RuntimeException.class, () -> json.readValue("{\"question\":\"你好\",\"returnSql\":1,\"returnQueryResult\":false}", AgentTurnRequest.class));
        assertTrue(json.readValue("{\"returnSql\":true,\"returnQueryResult\":false}", AgentTurnRequest.class).getReturnSql());
    }
}
