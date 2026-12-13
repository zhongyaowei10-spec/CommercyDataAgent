package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.integration.chat.ChatAgentModel;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ChatIntentRoutingTest {
    @Test void chatDoesNotReadBusinessDependenciesOrChangeConditions() {
        ChatAgentModel model = mock(ChatAgentModel.class);
        AnalyticsMapper analytics = mock(AnalyticsMapper.class); AgentFilterMapper filters = mock(AgentFilterMapper.class);
        ChatIntentResult intent = new ChatIntentResult(); intent.setProtocolVersion(1); intent.setIntent(ChatIntent.CHAT);
        intent.setAction(ChatAction.CHAT); intent.setTextOutputPreference(TextOutputPreference.AUTO); intent.setQuestion("SQL是什么");
        when(model.recognize(anyString(),any())).thenReturn(intent);
        AgentRunState run = new AgentRunState(); run.setQuestion("SQL是什么");run.setRequest(new AgentTurnRequest());
        run.getConfirmed().setCategoryId(1L); run.setStartedAt(Instant.now()); run.setStartedNanos(System.nanoTime());
        Clock clock = Clock.systemUTC();
        new RecognizeIntentService(model,clock).apply(run);
        new ResolveTaskService(analytics,filters,new AgentRoutingRules(new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(clock)),clock).apply(run);
        assertEquals(RouteDecision.CHAT,run.getRoute()); assertNull(run.getReleaseVersion()); assertNull(run.getSqlTask());
        assertEquals(1L,run.getConfirmed().getCategoryId()); verifyNoInteractions(analytics,filters);
    }

    @Test void relativeRangeUsesTheTurnAsOfInsteadOfLaterClockTime() {
        Instant asOf=Instant.parse("2026-12-12T04:00:00Z");Clock clock=Clock.fixed(asOf.plusSeconds(2),ZoneOffset.UTC);
        AnalyticsMapper analytics=mock(AnalyticsMapper.class);when(analytics.activeVersion()).thenReturn("V1");
        AgentRunState run=new AgentRunState();run.setStartedAt(asOf);
        ChatIntentResult intent=new ChatIntentResult();intent.setProtocolVersion(1);intent.setIntent(ChatIntent.BUSINESS);intent.setAction(ChatAction.QUERY);intent.setQuestion("本周实付");intent.setTextOutputPreference(TextOutputPreference.AUTO);
        intent.getConditionPatch().setChangedFields(java.util.List.of("metric","time"));intent.getConditionPatch().getValues().setMetric("paidAmount");intent.getConditionPatch().getValues().setPeriod("THIS_WEEK");run.setChatIntent(intent);
        new ResolveTaskService(analytics,mock(AgentFilterMapper.class),new AgentRoutingRules(new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(clock)),clock).apply(run);
        assertEquals(asOf,run.getResolved().getRangeEnd());
    }

    @Test void explanationIgnoresDataOutputOptionsAndNewTopicDoesNotInheritPendingPreference() {
        Clock clock=Clock.systemUTC();AnalyticsMapper analytics=mock(AnalyticsMapper.class);when(analytics.activeVersion()).thenReturn("V1");
        ResolveTaskService service=new ResolveTaskService(analytics,mock(AgentFilterMapper.class),new AgentRoutingRules(new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(clock)),clock);
        AgentRunState run=new AgentRunState();run.setStartedAt(clock.instant());run.getRequest().setReturnSql(false);run.getRequest().setReturnQueryResult(true);
        ChatIntentResult intent=new ChatIntentResult();intent.setProtocolVersion(1);intent.setIntent(ChatIntent.BUSINESS);intent.setAction(ChatAction.EXPLAIN);intent.setTextOutputPreference(TextOutputPreference.AUTO);intent.setQuestion("解释退款口径");run.setChatIntent(intent);
        service.apply(run);assertEquals(RouteDecision.EXPLAIN,run.getRoute());assertNull(run.getOutputPreference());
        intent.setAction(ChatAction.QUERY);intent.getConditionPatch().setNewTopic(true);run.setPendingPreference(new OutputPreference(true,false,PreferenceSource.UI));run.setRequest(new AgentTurnRequest());
        service.apply(run);assertTrue(run.getOutputPreference().getReturnQueryResult());assertEquals(PreferenceSource.DEFAULT,run.getOutputPreference().getSource());
    }
}
