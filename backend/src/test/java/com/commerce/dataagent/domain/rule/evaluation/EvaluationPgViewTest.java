package com.commerce.dataagent.domain.rule.evaluation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationPgViewTest {
    private final EvaluationViewBindingRules rules=new EvaluationViewBindingRules();
    @Test void acceptsPgQuotedFactsAndRejectsMysqlQuotesOrOtherSchemas() {
        assertDoesNotThrow(()->rules.validate("SELECT amount FROM \"evaluation_facts\".\"order_events\"","evaluation_facts"));
        assertThrows(IllegalArgumentException.class,()->rules.validate("SELECT amount FROM `evaluation_facts`.`order_events`","evaluation_facts"));
        assertThrows(IllegalArgumentException.class,()->rules.validate("SELECT amount FROM commerce.order_events","evaluation_facts"));
        assertThrows(IllegalArgumentException.class,()->rules.validate("SELECT answer FROM evaluation.reference_answers","evaluation_facts"));
    }
    @Test void jsonbKeyOrderDoesNotChangeCanonicalContent() {
        EvaluationContentHash hash=new EvaluationContentHash();
        assertEquals(hash.canonicalJson("{\"b\":2,\"a\":{\"d\":4,\"c\":null}}"),hash.canonicalJson("{\"a\":{\"c\":null,\"d\":4},\"b\":2}"));
    }
}
