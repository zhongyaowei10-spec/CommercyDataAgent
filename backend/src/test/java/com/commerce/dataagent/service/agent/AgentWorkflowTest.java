package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.sql.SqlAuditService;
import com.commerce.dataagent.domain.rule.agent.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AgentWorkflowTest {
    @Test void successfulGenerationConfirmsConditionsAndClarificationPreservesPreference() {
        AgentConversationMapper mapper=mock(AgentConversationMapper.class);SqlAuditService audit=mock(SqlAuditService.class);
        AgentConversation conversation=new AgentConversation();conversation.setRunToken("run");conversation.setConfirmedJson("{}");conversation.setPendingJson("[]");
        when(mapper.lockOwned(1,2)).thenReturn(conversation);when(mapper.complete(anyLong(),anyString(),anyString(),any(),anyString())).thenReturn(1);
        AgentPersistenceService persistence=new AgentPersistenceService(mapper,audit);
        AgentRunState run=new AgentRunState();run.setProtocolVersion(1);run.setConversationId(1);run.setOwnerId(2);run.setRunId("run");run.setReleaseVersion("V1");run.setSqlAsOf(Instant.now());
        run.setRoute(RouteDecision.SQL_GENERATED);run.setOutputPreference(new OutputPreference(true,false,PreferenceSource.UI));
        AgentConditions conditions=new AgentConditions();conditions.setMetric("paidAmount");conditions.setCategoryId(1L);run.setResolved(conditions);
        persistence.save(run);
        verify(mapper).complete(eq(1L),eq("run"),contains("paidAmount"),isNull(),eq("[]"));
        clearInvocations(mapper);run.setRoute(RouteDecision.CLARIFY);run.setPendingFields(List.of("time"));persistence.save(run);
        verify(mapper).complete(eq(1L),eq("run"),eq("{}"),argThat(value->value.contains("preference") && value.contains("returnQueryResult")),eq("[\"time\"]"));
    }
    @Test void chatAndExplanationDoNotOverwriteConfirmedOrPendingBusinessState() {
        AgentConversationMapper mapper=mock(AgentConversationMapper.class);AgentConversation c=new AgentConversation();c.setRunToken("run");c.setConfirmedJson("confirmed");c.setDraftJson("pending");c.setPendingJson("[]");
        when(mapper.lockOwned(1,2)).thenReturn(c);when(mapper.complete(anyLong(),anyString(),anyString(),any(),anyString())).thenReturn(1);
        SqlAuditService audit=mock(SqlAuditService.class);AgentPersistenceService persistence=new AgentPersistenceService(mapper,audit);
        AgentRunState run=new AgentRunState();run.setProtocolVersion(1);run.setConversationId(1);run.setOwnerId(2);run.setRunId("run");run.setRoute(RouteDecision.CHAT);
        persistence.save(run);verify(mapper).complete(1,"run","confirmed","pending","[]");verifyNoInteractions(audit);
    }
    @Test void explicitClearAndNewTopicOnlyRetainApplicableConditions() {
        AnalyticsMapper analytics=mock(AnalyticsMapper.class);when(analytics.activeVersion()).thenReturn("V1");Clock clock=Clock.systemUTC();
        ResolveTaskService service=new ResolveTaskService(analytics,mock(AgentFilterMapper.class),new AgentRoutingRules(new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(clock)),clock);
        AgentRunState run=new AgentRunState();run.setStartedAt(clock.instant());run.getConfirmed().setMetric("paidAmount");run.getConfirmed().setCategoryId(1L);
        ChatIntentResult intent=new ChatIntentResult();intent.setProtocolVersion(1);intent.setIntent(ChatIntent.BUSINESS);intent.setAction(ChatAction.QUERY);intent.setQuestion("不限制品类");intent.setTextOutputPreference(TextOutputPreference.AUTO);
        intent.getConditionPatch().setClearedFields(List.of("category"));run.setChatIntent(intent);
        service.apply(run);assertNull(run.getResolved().getCategoryId());assertEquals("paidAmount",run.getResolved().getMetric());
        intent.getConditionPatch().setNewTopic(true);service.apply(run);assertNull(run.getResolved().getMetric());assertNull(run.getResolved().getCategoryId());
    }
}
