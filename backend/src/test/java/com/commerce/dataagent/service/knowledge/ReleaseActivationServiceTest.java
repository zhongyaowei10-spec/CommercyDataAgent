package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.AnalyticsDashboardVO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.domain.vo.ReleaseActivationVO;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.service.agent.AgentConversationService;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReleaseActivationServiceTest {
    private KnowledgeMapper knowledge;
    private AnalyticsMapper analytics;
    private AnalyticsService analyticsService;
    private AgentConversationService conversations;
    private KnowledgeVectorIndex index;
    private PlatformTransactionManager transactions;

    @BeforeEach
    void setUp() {
        knowledge = mock(KnowledgeMapper.class);
        analytics = mock(AnalyticsMapper.class);
        analyticsService = mock(AnalyticsService.class);
        conversations = mock(AgentConversationService.class);
        index = mock(KnowledgeVectorIndex.class);
        transactions = mock(PlatformTransactionManager.class);
        when(analytics.lockActiveVersion()).thenAnswer(call -> analytics.activeVersion());
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "n/a", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void returnsCurrentVersionWithoutSwitchingAgain() {
        when(knowledge.build("K-1")).thenReturn(build("K-1", "INDEXED"));
        when(analytics.activeVersion()).thenReturn("K-1");

        ReleaseActivationVO view = service().activate("K-1");

        assertTrue(view.isActive());
        assertEquals("K-1", view.getActiveVersion());
        verify(index, never()).search(any(), anyString(), any(), anyInt());
        verify(analytics, never()).switchActive(anyString());
        verify(knowledge, never()).markActivated(anyString(), anyLong());
    }

    @Test
    void rejectsCandidateWhoseIndexIsNotReady() {
        when(knowledge.build("K-1")).thenReturn(build("K-1", "BUILDING"));
        when(analytics.activeVersion()).thenReturn("V1");

        AnalyticsFailure failure = assertThrows(AnalyticsFailure.class, () -> service().activate("K-1"));

        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        verify(knowledge, never()).releaseEntries(anyString());
        verify(analytics, never()).switchActive(anyString());
    }

    @Test
    void keepsActiveVersionWhenCandidateVectorIsInvisible() {
        when(knowledge.build("K-1")).thenReturn(build("K-1", "INDEXED"));
        when(analytics.activeVersion()).thenReturn("V1");
        when(knowledge.releaseEntries("K-1")).thenReturn(List.of(entry("BUSINESS_ALIAS", "实付金额", null)));
        when(index.search(any(), eq("实付金额"), isNull(), eq(20))).thenReturn(List.of());

        AnalyticsFailure failure = assertThrows(AnalyticsFailure.class, () -> service().activate("K-1"));

        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertTrue(failure.getBody().getDetail().contains("向量检索未命中"));
        verify(knowledge).activationFailed(eq("K-1"), contains("当前生效版本继续服务"));
        verify(analytics, never()).switchActive(anyString());
    }

    @Test
    void stopsWhenRepresentativeQuestionFails() {
        when(knowledge.build("K-1")).thenReturn(build("K-1", "INDEXED"));
        when(analytics.activeVersion()).thenReturn("V1");
        when(knowledge.releaseEntries("K-1")).thenReturn(List.of(entry("QUESTION_EXAMPLE", "上月实付金额", "QUERY")));
        when(index.search(any(), eq("上月实付金额"), isNull(), eq(20))).thenReturn(List.of(new KnowledgeSearchVO()));
        AgentTurnVO turn = new AgentTurnVO();
        turn.setStatus("RETRYABLE_FAILURE");
        when(conversations.trial(eq("K-1"), any())).thenReturn(turn);

        AnalyticsFailure failure = assertThrows(AnalyticsFailure.class, () -> service().activate("K-1"));

        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        verify(knowledge).activationFailed(eq("K-1"), contains("试问失败"));
        verify(analytics, never()).switchActive(anyString());
    }

    @Test
    void switchesPointerOnlyAfterVisibilityQuestionAndReconciliationPass() {
        when(knowledge.build("K-1")).thenReturn(build("K-1", "INDEXED"));
        when(analytics.activeVersion()).thenReturn("V1");
        when(knowledge.releaseEntries("K-1")).thenReturn(List.of(entry("QUESTION_EXAMPLE", "上月实付金额", "QUERY")));
        when(index.search(any(), eq("上月实付金额"), isNull(), eq(20))).thenReturn(List.of(new KnowledgeSearchVO()));
        AgentTurnVO turn = new AgentTurnVO();
        turn.setStatus("QUERY");
        when(conversations.trial(eq("K-1"), any())).thenReturn(turn);
        when(analytics.rules("K-1")).thenReturn(List.of(rule("paidAmount")));
        when(analytics.rules("V1")).thenReturn(List.of(rule("paidAmount")));
        when(analyticsService.previewRules(any(), anyList(), eq("K-1"))).thenReturn(dashboard("318"));
        when(analyticsService.queryAtVersion(any(), eq("V1"))).thenReturn(dashboard("318"));
        when(knowledge.adminId("admin")).thenReturn(7L);
        when(analytics.switchActive("K-1")).thenReturn(1);

        ReleaseActivationVO view = service().activate("K-1");

        assertTrue(view.isActive());
        assertEquals(1, view.getRepresentativeQuestions());
        assertEquals(1, view.getVisibleHits());
        assertEquals("生效 V1=318；候选 K-1=318", view.getReconciliation().get("paidAmount"));
        verify(analytics).switchActive("K-1");
        verify(analytics).markReleaseActivated("K-1");
        verify(knowledge).markActivated("K-1", 7L);
    }

    private ReleaseActivationService service() {
        return new ReleaseActivationService(knowledge, analytics, analyticsService, conversations, index, transactions,
                Clock.fixed(Instant.parse("2026-12-11T10:00:00Z"), ZoneOffset.UTC));
    }

    private KnowledgeBuildPO build(String version, String status) {
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion(version);
        build.setStatus(status);
        build.setIndexedCount(1);
        return build;
    }

    private KnowledgeEntry entry(String type, String title, String expectedIntent) {
        KnowledgeEntry entry = new KnowledgeEntry();
        entry.setKnowledgeType(type);
        entry.setTitle(title);
        entry.setExpectedIntent(expectedIntent);
        entry.setEnabled(true);
        return entry;
    }

    private AnalyticsRule rule(String metricId) {
        AnalyticsRule rule = new AnalyticsRule();
        rule.setMetricId(metricId);
        return rule;
    }

    private AnalyticsDashboardVO dashboard(String amount) {
        AnalyticsDashboardVO dashboard = new AnalyticsDashboardVO();
        Map<String, BigDecimal> metrics = new LinkedHashMap<>();
        metrics.put("paidAmount", new BigDecimal(amount));
        dashboard.setMetrics(metrics);
        return dashboard;
    }
}
