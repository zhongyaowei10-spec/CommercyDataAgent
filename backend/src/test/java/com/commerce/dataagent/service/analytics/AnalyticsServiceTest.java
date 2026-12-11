package com.commerce.dataagent.service.analytics;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsRules;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import java.time.Clock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class AnalyticsServiceTest {
    @Test
    void selectedQuantityUsesQuantityRuleForTrendAndRankings() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", "", List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AnalyticsMapper mapper = mock(AnalyticsMapper.class);
        List<AnalyticsRule> rules = new ArrayList<>();
        for (String metric : List.of("paidAmount", "paidOrders", "quantity", "refundAmount")) {
            AnalyticsRule rule = new AnalyticsRule();
            rule.setMetricId(metric); rule.setEventType("refundAmount".equals(metric) ? "REFUND" : "PAYMENT");
            rule.setTimeField("EVENT_OCCURRED_AT"); rule.setValueField("quantity".equals(metric) ? "QUANTITY" : "LINE_AMOUNT");
            rule.setAggregation("SUM");
            rules.add(rule);
        }
        when(mapper.rules("V1")).thenReturn(rules);
        when(mapper.releaseExists("V1")).thenReturn(true);
        when(mapper.releaseReadable("V1")).thenReturn(true);
        when(mapper.aggregate(any(), any(), any(), anyString())).thenReturn(List.of());
        Clock clock = Clock.systemUTC();
        AnalyticsService service = new AnalyticsService(mapper, new AnalyticsTimeRanges(clock), new AnalyticsRules(), clock);
        AnalyticsQuery query = new AnalyticsQuery(); query.setMetric("quantity");
        service.queryAtVersion(query, "V1");
        for (String group : List.of("DAY", "CATEGORY", "SKU")) {
            verify(mapper).aggregate(argThat(rule -> "quantity".equals(rule.getMetricId())), any(), same(query), eq(group));
        }
    }
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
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
}
