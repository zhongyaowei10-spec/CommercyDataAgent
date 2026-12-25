package com.commerce.dataagent.domain.rule.evaluation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationViewBindingRulesTest {
    @Test void acceptsOnlyTheRegisteredFactsDatabase() {
        EvaluationViewBindingRules rules = new EvaluationViewBindingRules();
        rules.validate("SELECT id FROM \"eval_facts\".\"orders\"","eval_facts");
        assertThrows(IllegalArgumentException.class, () -> rules.validate("SELECT id FROM commerce.orders","eval_facts"));
        assertThrows(IllegalArgumentException.class, () -> rules.validate("SELECT id FROM eval_facts.accounts","eval_facts"));
        assertThrows(IllegalArgumentException.class, () -> rules.validate("SELECT id FROM eval_facts.evaluation_cases","eval_facts"));
        assertThrows(IllegalArgumentException.class, () -> rules.validate(null,"eval_facts"));
    }
}
