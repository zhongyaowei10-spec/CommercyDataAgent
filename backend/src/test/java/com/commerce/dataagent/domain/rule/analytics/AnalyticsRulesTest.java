package com.commerce.dataagent.domain.rule.analytics;

import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.exception.AnalyticsFailure;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnalyticsRulesTest {
    @Test
    void rejectsTextSumBeforeQueryExecution() {
        List<AnalyticsRule> rules = initialRules();
        rules.getFirst().setValueField("PRODUCT_NAME");
        assertThrows(AnalyticsFailure.class, () -> new AnalyticsRules().validate(rules));
    }

    @Test
    void rejectsCyclesAndMissingDependencies() {
        List<AnalyticsRule> rules = initialRules();
        AnalyticsRule rule = rules.getFirst();
        rule.setOperation("ADD");
        rule.setLeftMetric("paidAmount");
        rule.setRightMetric("quantity");
        assertThrows(AnalyticsFailure.class, () -> new AnalyticsRules().validate(rules));
        rule.setLeftMetric("unknown");
        assertThrows(AnalyticsFailure.class, () -> new AnalyticsRules().validate(rules));
    }

    private List<AnalyticsRule> initialRules() {
        List<AnalyticsRule> rules = new ArrayList<>();
        for (String id : List.of("paidAmount", "paidOrders", "quantity", "refundAmount")) {
            AnalyticsRule rule = new AnalyticsRule();
            rule.setMetricId(id);
            rule.setTimeField("EVENT_OCCURRED_AT");
            rule.setValueField("LINE_AMOUNT");
            rule.setEventType("PAYMENT");
            rule.setAggregation("SUM");
            rules.add(rule);
        }
        return rules;
    }
}
