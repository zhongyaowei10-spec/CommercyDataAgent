package com.commerce.dataagent.service.agent;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.commerce.dataagent.config.AgentGraphConfiguration;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.rule.agent.*;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.vo.AnalyticsDashboardVO;
import com.commerce.dataagent.integration.chat.AgentIntentModel;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class AgentWorkflowTest {
    private final AnalyticsMapper mapper = mock(AnalyticsMapper.class);
    private final AnalyticsService analytics = mock(AnalyticsService.class);
    private final AgentIntentModel model = mock(AgentIntentModel.class);
    private final AgentKnowledgeService knowledge = mock(AgentKnowledgeService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-11T04:00:00Z"), ZoneOffset.UTC);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void queryPinsVersionAndZeroIsSuccessWhileExplanationAndMissingDataSkipQuery() throws Exception {
        CompiledGraph graph = graph();
        for (String intent : List.of("QUERY", "EXPLAIN", "CLARIFY")) {
            when(model.parse(anyString(), any(), anyList())).thenReturn(candidate(intent, "paidAmount"));
            AgentRunState result = AgentGraphConfiguration.invoke(graph, input());
            assertEquals(RouteDecision.valueOf(intent), result.getRoute());
            assertEquals("QUERY".equals(intent) ? "V1" : "V2", result.getReleaseVersion());
            assertEquals("saveTurn", result.getPath().getLast());
        }
        verify(analytics, times(1)).queryAtVersion(any(), eq("V1"));
        when(model.parse(anyString(), any(), anyList())).thenReturn(candidate("QUERY", "conversionRate"));
        assertEquals(RouteDecision.MISSING_DATA, AgentGraphConfiguration.invoke(graph, input()).getRoute());
        verifyNoMoreInteractions(analytics);
    }

    @Test
    void modelAndDatabaseFailuresAreRetryableAndNeverPresentedAsZero() throws Exception {
        CompiledGraph graph = graph();
        when(model.parse(anyString(), any(), anyList())).thenThrow(new IllegalStateException("private vendor content"));
        AgentRunState failed = AgentGraphConfiguration.invoke(graph, input());
        assertEquals(RouteDecision.RETRYABLE_FAILURE, failed.getRoute());
        assertNull(failed.getDashboard());
        verifyNoInteractions(analytics);
        doReturn(candidate("QUERY", "paidAmount")).when(model).parse(anyString(), any(), anyList());
        when(analytics.queryAtVersion(any(), anyString())).thenThrow(new org.springframework.dao.QueryTimeoutException("secret sql"));
        failed = AgentGraphConfiguration.invoke(graph, input());
        assertEquals(RouteDecision.RETRYABLE_FAILURE, failed.getRoute());
        assertEquals("saveTurn", failed.getPath().getLast());
        assertFalse(failed.getMessage().contains("secret"));
    }

    @Test
    void unauthorizedGraphInvocationStopsBeforeKnowledgeModelAndQuery() throws Exception {
        CompiledGraph graph = graph();
        SecurityContextHolder.clearContext();
        assertThrows(Exception.class, () -> AgentGraphConfiguration.invoke(graph, input()));
        verifyNoInteractions(model, knowledge, analytics);
    }

    private CompiledGraph graph() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", "", List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        when(mapper.activeVersion()).thenReturn("V1", "V2");
        AnalyticsRule rule = new AnalyticsRule();
        rule.setMetricId("paidAmount"); rule.setLabel("实付金额");
        when(mapper.rules(anyString())).thenReturn(List.of(rule));
        AnalyticsDashboardVO dashboard = new AnalyticsDashboardVO();
        dashboard.setRuleVersion("V1");
        dashboard.setMetrics(Map.of("paidAmount", BigDecimal.ZERO));
        when(analytics.queryAtVersion(any(), anyString())).thenReturn(dashboard);
        AgentKnowledgeService evidence = new AgentKnowledgeService(mock(KnowledgeMapper.class), null);
        return AgentGraphConfiguration.compile(new LoadContextService(mapper)::apply,
                new RetrieveKnowledgeService(knowledge)::apply, new ParseIntentService(model)::apply,
                new ValidateRouteService(new AgentRoutingRules(new AnalyticsTimeRanges(clock)), mapper, mock(AgentFilterMapper.class))::apply,
                new ExecuteQueryService(analytics, mapper)::apply,
                new ComposeAnswerService(mapper, mock(KnowledgeMapper.class), evidence)::apply, s -> {});
    }
    private AgentRunState input() {
        AgentRunState state = new AgentRunState();
        state.setOwnerName("operator-a"); state.setQuestion("本周实付金额");
        return state;
    }
    private AgentIntentCandidate candidate(String intent, String metric) {
        AgentIntentCandidate candidate = new AgentIntentCandidate();
        candidate.setIntent(intent); candidate.setMetric(metric); candidate.setPeriod("THIS_WEEK");
        candidate.setOverrides(List.of("metric", "time"));
        return candidate;
    }
}
