package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;
import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.commerce.dataagent.config.AgentGraphConfiguration;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.agent.*;
import com.commerce.dataagent.domain.rule.sql.*;
import com.commerce.dataagent.integration.chat.ChatAgentModel;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ChatAgentWorkflowTest {
    final Clock clock=Clock.systemUTC();
    final AnalyticsMapper analytics=mock(AnalyticsMapper.class);
    final AgentFilterMapper filters=mock(AgentFilterMapper.class);
    final ChatAgentModel model=mock(ChatAgentModel.class);
    final SqlAgentService sql=mock(SqlAgentService.class);
    final SqlCatalogService catalogs=mock(SqlCatalogService.class);
    final ReadOnlyQueryClient client=mock(ReadOnlyQueryClient.class);
    final SqlKnowledgeService knowledge=mock(SqlKnowledgeService.class);
    final AgentConversationMapper conversations=mock(AgentConversationMapper.class);
    final AtomicInteger saves=new AtomicInteger();
    @BeforeEach void setup() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("operator-a","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        when(conversations.ownerId("operator-a")).thenReturn(0L);
        com.commerce.dataagent.domain.entity.AgentConversation conversation=new com.commerce.dataagent.domain.entity.AgentConversation();conversation.setRunToken("run");when(conversations.owned(0,0)).thenReturn(conversation);
        when(analytics.activeVersion()).thenReturn("V1");
        when(catalogs.snapshot("V1")).thenReturn(new SqlCatalogSnapshot("S1","V1","commerce_query",Map.of("q_orders",Set.of("id")),List.of(),Map.of("q_orders",Map.of("id","bigint"))));
        when(client.available()).thenReturn(true);
        when(client.execute(any(),anyLong())).thenReturn(new SqlResult(List.of(new SqlColumn("id","BIGINT",null)),List.of(List.of(7)),false,Instant.now(),1));
        SqlCandidate candidate=new SqlCandidate();candidate.setSql("SELECT id FROM q_orders");
        SqlAgentResult result=new SqlAgentResult();result.setProtocolVersion(2);result.setStatus(SqlGenerationStatus.READY);result.setCandidate(candidate);
        when(sql.generate(any(), any(), any(), any())).thenReturn(result);when(model.reply(anyString(),any())).thenReturn("你好");
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    void intent(ChatAction action) {
        ChatIntentResult result=new ChatIntentResult();result.setProtocolVersion(1);result.setQuestion("问题");
        result.setAction(action);result.setIntent(action==ChatAction.CHAT ? ChatIntent.CHAT : action==ChatAction.GENERATE_SQL ? ChatIntent.SQL_GENERATION : ChatIntent.BUSINESS);
        result.setTextOutputPreference(TextOutputPreference.AUTO);when(model.recognize(anyString(),any())).thenReturn(result);
    }
    AgentRunState input() {
        AgentRunState run=new AgentRunState();run.setQuestion("问题");run.setOwnerName("operator-a");run.setRunId("run");
        run.setStartedAt(clock.instant());run.setStartedNanos(System.nanoTime());return run;
    }
    CompiledGraph graph() throws Exception {
        return AgentGraphConfiguration.compile(new LoadContextService(analytics)::apply,new RecognizeIntentService(model,clock)::apply,
            new ResolveTaskService(analytics,filters,new AgentRoutingRules(new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(clock)),clock)::apply,
            new RetrieveKnowledgeService(knowledge)::apply,new DelegateSqlAgentService(sql,catalogs,clock)::apply,
            new ExecuteRetrievalToolService(knowledge,catalogs,conversations,clock)::apply,
            new ValidateSqlService(new SqlValidationService(new SqlPolicy(),new PublishedMetricPolicy(),analytics))::apply,
            new PrepareSqlRepairService(clock)::apply,
            new ExecuteQueryService(new SqlExecutionService(catalogs,client,clock,conversations))::apply,
            new ComposeAnswerService(analytics,mock(KnowledgeMapper.class),knowledge,model,clock)::apply,s->saves.incrementAndGet());
    }
    @Test void greetingHasNoBusinessDependencies() throws Exception {
        intent(ChatAction.CHAT);AgentRunState result=AgentGraphConfiguration.invoke(graph(),input());
        assertEquals(RouteDecision.CHAT,result.getRoute());assertEquals("你好",result.getMessage());assertNull(result.getReleaseVersion());
        verifyNoInteractions(sql,catalogs,client,knowledge,analytics);assertEquals(1,saves.get());
    }
    @Test void sqlOnlyNeverExecutesEvenWhenExecutorDisabled() throws Exception {
        intent(ChatAction.GENERATE_SQL);when(client.available()).thenReturn(false);
        AgentRunState result=AgentGraphConfiguration.invoke(graph(),input());
        assertEquals(RouteDecision.SQL_GENERATED,result.getRoute());assertEquals(ExecutionStatus.NOT_EXECUTED,result.getExecutionStatus());
        assertNotNull(result.getValidatedSql());assertNull(result.getSqlResult());verifyNoInteractions(client);assertEquals(1,saves.get());
    }
    @Test void resultOnlyAndDefaultBothUseSqlAndSingleExecution() throws Exception {
        intent(ChatAction.QUERY);AgentRunState run=input();run.getRequest().setReturnSql(false);run.getRequest().setReturnQueryResult(true);
        AgentRunState result=AgentGraphConfiguration.invoke(graph(),run);
        assertEquals(RouteDecision.QUERY,result.getRoute());assertEquals(ExecutionStatus.EXECUTED,result.getExecutionStatus());assertNotNull(result.getSqlResult());
        verify(client,times(1)).execute(any(),anyLong());verify(sql,times(1)).generate(any(), any(), any(), any());assertEquals(1,saves.get());
    }
    @Test void invalidSqlAndFailedGenerationNeverExecute() throws Exception {
        intent(ChatAction.QUERY);SqlCandidate c=new SqlCandidate();c.setSql("DELETE FROM q_orders");SqlAgentResult ready=new SqlAgentResult();ready.setProtocolVersion(2);ready.setStatus(SqlGenerationStatus.READY);ready.setCandidate(c);
        when(sql.generate(any(), any(), any(), any())).thenReturn(ready);
        assertEquals(RouteDecision.RETRYABLE_FAILURE,AgentGraphConfiguration.invoke(graph(),input()).getRoute());
        SqlAgentResult failure=new SqlAgentResult();failure.setProtocolVersion(2);failure.setStatus(SqlGenerationStatus.FAILURE);failure.setFailureCode("BAD_FORMAT");
        when(sql.generate(any(), any(), any(), any())).thenReturn(failure);
        assertEquals(RouteDecision.RETRYABLE_FAILURE,AgentGraphConfiguration.invoke(graph(),input()).getRoute());verifyNoInteractions(client);
    }
    @Test void identityLossAfterDelegationBlocksExecution() throws Exception {
        intent(ChatAction.QUERY);
        when(sql.generate(any(), any(), any(), any())).thenAnswer(call->{SecurityContextHolder.clearContext();SqlAgentResult ready=new SqlAgentResult();ready.setProtocolVersion(2);ready.setStatus(SqlGenerationStatus.READY);SqlCandidate c=new SqlCandidate();c.setSql("SELECT id FROM q_orders");ready.setCandidate(c);return ready;});
        assertThrows(Exception.class,()->AgentGraphConfiguration.invoke(graph(),input()));verifyNoInteractions(client);
    }

    @Test
    void retryStartsFreshAndRequiresOwnershipEvenOnIdempotentHit() {
        tools.jackson.databind.json.JsonMapper json = tools.jackson.databind.json.JsonMapper.builder().build();
        AgentRunState failed = input();
        failed.setRoute(RouteDecision.RETRYABLE_FAILURE);
        failed.setSqlAsOf(Instant.parse("2026-12-09T00:00:00Z"));
        failed.setResolved(new AgentConditions());
        failed.getResolved().setMetric("paidAmount");
        failed.setOutputPreference(new OutputPreference(false, true, PreferenceSource.UI));
        failed.setReleaseVersion("V1");
        failed.getSqlLoopState().setRepairCount(1);
        failed.getSqlLoopState().setModelCallCount(3);
        failed.getSqlToolState().getRequestedKeys().add("prior-tool");
        failed.setSqlValidationFeedback(new SqlValidationFeedback());
        failed.setSqlCandidate(new SqlCandidate());
        failed.setMessage("failed-private-message");
        com.commerce.dataagent.domain.entity.AgentTurn original = new com.commerce.dataagent.domain.entity.AgentTurn();
        original.setStatus("RETRYABLE_FAILURE");
        original.setId(7L);
        original.setQuestion("原问题");
        original.setSnapshotJson(json.writeValueAsString(failed));
        when(conversations.turn(0, 7)).thenReturn(original);
        when(conversations.recentTurns(0)).thenReturn(List.of(original));
        AgentPersistenceService persistence = mock(AgentPersistenceService.class);
        com.commerce.dataagent.domain.entity.AgentConversation conversation = conversations.owned(0, 0);
        conversation.setConfirmedJson("{}");
        conversation.setPendingJson("[]");
        when(persistence.claim(eq(0L),eq(0L),anyString())).thenReturn(conversation);
        com.commerce.dataagent.domain.entity.AgentTurn saved = new com.commerce.dataagent.domain.entity.AgentTurn();
        saved.setId(8L);
        saved.setStatus("QUERY");
        saved.setSnapshotJson(json.writeValueAsString(new AgentRunState()));
        when(conversations.turn(0, 8)).thenReturn(saved);
        AtomicInteger calls = new AtomicInteger();
        AgentConversationService service = new AgentConversationService(conversations, persistence, next -> {
            calls.incrementAndGet();
            assertNotEquals(failed.getRunId(), next.getRunId());
            assertEquals(failed.getSqlAsOf(), next.getSqlAsOf());
            assertEquals(failed.getOutputPreference(), next.getOutputPreference());
            assertEquals("paidAmount", next.getResolved().getMetric());
            assertEquals("V1", next.getRetryReleaseVersion());
            assertEquals(0, next.getSqlLoopState().getModelCallCount());
            assertEquals(0, next.getSqlLoopState().getRepairCount());
            assertTrue(next.getSqlToolState().getRequestedKeys().isEmpty());
            assertNull(next.getSqlValidationFeedback());
            assertNull(next.getSqlCandidate());
            assertTrue(next.getChatContext().getMessages().isEmpty());
            next.setTurnId(8L);
            return next;
        }, clock);
        assertEquals(8L, service.retry(0, 7).getId());
        when(conversations.retried(0, 7)).thenReturn(saved);
        assertEquals(8L, service.retry(0, 7).getId());
        failed.setTrial(true);
        original.setSnapshotJson(json.writeValueAsString(failed));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.retry(0, 7));
        failed.setTrial(false);
        original.setSnapshotJson(json.writeValueAsString(failed));
        when(conversations.owned(0, 0)).thenReturn(null);
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.retry(0, 7));
        assertEquals(1, calls.get());
    }

    @Test
    void failedAndObsoleteRetriesLeaveExistingDraftAloneButRealClarificationWritesIt() {
        com.commerce.dataagent.domain.entity.AgentConversation conversation = conversations.owned(0, 0);
        conversation.setConfirmedJson("{}");
        conversation.setDraftJson("existing");
        conversation.setPendingJson("[]");
        when(conversations.lockOwned(0, 0)).thenReturn(conversation);
        when(conversations.complete(eq(0L), eq("run"), anyString(), any(), anyString())).thenReturn(1);
        AgentPersistenceService persistence = new AgentPersistenceService(conversations);
        AgentRunState failed = input();
        failed.setRoute(RouteDecision.RETRYABLE_FAILURE);
        persistence.save(failed);
        AgentRunState stale = input();
        stale.setRetryOf(2L);
        stale.setRetryReleaseVersion("V0");
        intent(ChatAction.QUERY);
        stale.setChatIntent(model.recognize("问题", stale.getChatContext()));
        new ResolveTaskService(analytics, filters, new AgentRoutingRules(
                new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(clock)), clock).apply(stale);
        assertEquals("规则已更新，请重新提问。", stale.getMessage());
        persistence.save(stale);
        verify(conversations, times(2)).complete(0, "run", "{}", "existing", "[]");
        AgentRunState incomplete = input();
        incomplete.setRoute(RouteDecision.CLARIFY);
        incomplete.setPendingFields(List.of("metric"));
        incomplete.setOutputPreference(new OutputPreference(true, false, PreferenceSource.UI));
        persistence.save(incomplete);
        verify(conversations).complete(eq(0L), eq("run"), eq("{}"), contains("returnSql"), contains("metric"));
    }
}
