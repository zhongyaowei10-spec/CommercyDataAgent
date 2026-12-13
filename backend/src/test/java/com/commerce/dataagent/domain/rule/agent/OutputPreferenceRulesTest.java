package com.commerce.dataagent.domain.rule.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OutputPreferenceRulesTest {
    private final OutputPreferenceRules rules = new OutputPreferenceRules();
    private ChatIntentResult intent(ChatAction action, TextOutputPreference text) {
        ChatIntentResult result = new ChatIntentResult();
        result.setAction(action); result.setTextOutputPreference(text);
        return result;
    }
    @Test void autoAndSqlRequestDoNotExecute() {
        OutputPreference preference = rules.resolve(new AgentTurnRequest(), intent(ChatAction.GENERATE_SQL, TextOutputPreference.AUTO), null);
        assertTrue(preference.getReturnSql()); assertFalse(preference.getReturnQueryResult());
    }
    @Test void autoQueryReturnsBoth() {
        OutputPreference preference = rules.resolve(new AgentTurnRequest(), intent(ChatAction.QUERY, TextOutputPreference.AUTO), null);
        assertTrue(preference.getReturnSql()); assertTrue(preference.getReturnQueryResult());
    }
    @Test void uiResultOnlyOverridesTextSqlOnly() {
        AgentTurnRequest request = new AgentTurnRequest(); request.setReturnSql(false); request.setReturnQueryResult(true);
        OutputPreference result = rules.resolve(request, intent(ChatAction.GENERATE_SQL, TextOutputPreference.SQL_ONLY), null);
        assertFalse(result.getReturnSql()); assertTrue(result.getReturnQueryResult()); assertEquals(PreferenceSource.UI, result.getSource());
    }
    @Test void explicitBothOverridesText() {
        AgentTurnRequest request = new AgentTurnRequest(); request.setReturnSql(true); request.setReturnQueryResult(true);
        assertTrue(rules.resolve(request, intent(ChatAction.GENERATE_SQL, TextOutputPreference.SQL_ONLY), null).getReturnQueryResult());
    }
    @Test void rejectsPartialAndBothFalseBeforeModel() {
        AgentTurnRequest request = new AgentTurnRequest(); request.setReturnSql(true);
        assertThrows(IllegalArgumentException.class, () -> rules.validateRequest(request));
        request.setReturnSql(false); request.setReturnQueryResult(false);
        assertThrows(IllegalArgumentException.class, () -> rules.validateRequest(request));
    }
    @Test void conflictingTextClarifies() {
        assertThrows(IllegalArgumentException.class, () -> rules.resolve(new AgentTurnRequest(), intent(ChatAction.QUERY, TextOutputPreference.CONFLICT), null));
    }
    @Test void pendingIsLowerThanCurrentTextAndHigherThanDefault() {
        OutputPreference pending = new OutputPreference(true, false, PreferenceSource.UI);
        assertFalse(rules.resolve(new AgentTurnRequest(), intent(ChatAction.QUERY, TextOutputPreference.AUTO), pending).getReturnQueryResult());
        assertFalse(rules.resolve(new AgentTurnRequest(), intent(ChatAction.QUERY, TextOutputPreference.RESULT_ONLY), pending).getReturnSql());
    }
}
