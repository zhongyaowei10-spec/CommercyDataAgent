package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.po.AnalyticsRulePO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AnalyticsRulesTest {
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsTextSumBeforeQueryExecution() {
        List<AnalyticsRulePO> rules = initialRules();
        rules.getFirst().setValueField("PRODUCT_NAME");
        assertThrows(AnalyticsFailure.class, () -> new AnalyticsRules().validate(rules));
    }

    @Test
    void rejectsCyclesAndMissingDependencies() {
        List<AnalyticsRulePO> rules = initialRules();
        AnalyticsRulePO rule = rules.getFirst();
        rule.setOperation("ADD");
        rule.setLeftMetric("paidAmount");
        rule.setRightMetric("quantity");
        assertThrows(AnalyticsFailure.class, () -> new AnalyticsRules().validate(rules));
        rule.setLeftMetric("unknown");
        assertThrows(AnalyticsFailure.class, () -> new AnalyticsRules().validate(rules));
    }

    @Test
    void serviceRejectsUnauthenticatedInvocationBeforeAccessingMapper() {
        AnalyticsMapper mapper = mock(AnalyticsMapper.class);
        Clock clock = Clock.systemUTC();
        AnalyticsService service = new AnalyticsService(mapper, new AnalyticsTimeRanges(clock),
                new AnalyticsRules(), clock);
        assertThrows(AccessDeniedException.class, () -> service.query(new AnalyticsQuery()));
        assertThrows(AccessDeniedException.class, () -> service.details(new AnalyticsQuery()));
        verifyNoInteractions(mapper);
    }

    private List<AnalyticsRulePO> initialRules() {
        List<AnalyticsRulePO> rules = new ArrayList<>();
        for (String id : List.of("paidAmount", "paidOrders", "quantity", "refundAmount")) {
            AnalyticsRulePO rule = new AnalyticsRulePO();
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
