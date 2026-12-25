package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.config.AgentGraphConfiguration;
import com.commerce.dataagent.service.agent.ExecuteRetrievalToolService.SqlRetrievalBatch;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.*;
import com.commerce.dataagent.integration.chat.SqlIntentModel;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.mockito.InOrder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExecuteRetrievalToolServiceTest {
    private final Clock clock = Clock.systemUTC();
    private final AgentConversationMapper owners = mock(AgentConversationMapper.class);
    private final SqlCatalogService catalogs = spy(new SqlCatalogService(mock(SqlCatalogMapper.class)));
    private final SqlKnowledgeService knowledge = spy(new SqlKnowledgeService(mock(KnowledgeMapper.class), mock(com.commerce.dataagent.integration.vector.KnowledgeVectorIndex.class)));
    private final SqlIndexService indexes = mock(SqlIndexService.class);
    private final SqlIntentModel model = mock(SqlIntentModel.class);
    private final SqlAgentService sql = new SqlAgentService(catalogs, indexes, model, knowledge,
            mock(AnalyticsMapper.class), mock(KnowledgeMapper.class));
    private final SqlToolRequest business = new SqlToolRequest("a", SqlToolRequest.BUSINESS,
            new SqlToolRequest.Arguments("实付", List.of("FIELD_DEFINITION"), 3, null, null));
    private final SqlToolRequest schema = schema("b");
    private final AgentRunState run = new AgentRunState();
    private final AtomicInteger executions = new AtomicInteger();
    private final AtomicInteger saves = new AtomicInteger();

    private SqlToolRequest schema(String table) {
        return new SqlToolRequest("s", SqlToolRequest.SCHEMA,
                new SqlToolRequest.Arguments(null, null, null, List.of(table), List.of()));
    }

    @BeforeEach
    void setup() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("owner", "",
                List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AgentConversation conversation = new AgentConversation();
        conversation.setRunToken("run");
        when(owners.ownerId("owner")).thenReturn(0L);
        when(owners.owned(0, 0)).thenReturn(conversation);
        run.setRunId("run");
        run.setOwnerName("owner");
        run.setReleaseVersion("v");
        run.setSqlAsOf(Instant.now());
        run.setStartedNanos(System.nanoTime());
        run.setQuestion("查询订单");
        run.setResolved(new AgentConditions());
        run.setRoute(RouteDecision.QUERY);
        run.setOutputPreference(new OutputPreference(true, false, null));
        doReturn(new SqlCatalogSnapshot("s","v","db", Map.of("a", Set.of("id"),"b", Set.of("id")),
                List.of(), Map.of("a", Map.of("id","long"),"b",Map.of("id","long")))).when(catalogs).snapshot("v");
        doNothing().when(catalogs).verifyPhysical(any());
        doReturn(List.of()).when(catalogs).coverage();
        doNothing().when(knowledge).recall(any());
        doReturn(List.of(new KnowledgeEntry("new","FIELD_DEFINITION","title","body","field",null,true)))
                .when(knowledge).searchBusinessKnowledge(any(),any());
        when(indexes.recall(any(),anyString())).thenReturn(List.of(
                new KnowledgeEntry("table","TABLE_DEFINITION","a","a","a",null,true)));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private SqlAgentResult request(SqlToolRequest... items) {
        SqlAgentResult result = new SqlAgentResult();
        result.setProtocolVersion(2);
        result.setStatus(SqlGenerationStatus.NEED_TOOL);
        result.setToolRequests(List.of(items));
        return result;
    }

    private AgentRunState invoke(SqlAgentResult first, SqlAgentResult... remaining) throws Exception {
        when(model.generate(any())).thenReturn(first, remaining);
        AgentRunState result = AgentGraphConfiguration.invoke(AgentGraphConfiguration.compile(
                s -> {}, s -> {}, s -> {}, s -> {},
                new DelegateSqlAgentService(sql,catalogs,clock)::apply,
                new ExecuteRetrievalToolService(knowledge,catalogs,owners,clock)::apply,
                new ValidateSqlService(new SqlValidationService(new com.commerce.dataagent.domain.rule.sql.SqlPolicy(),
                        new com.commerce.dataagent.domain.rule.sql.PublishedMetricPolicy(), mock(AnalyticsMapper.class)))::apply,
                new PrepareSqlRepairService(clock)::apply,
                s -> {
                    assertNotNull(s.getValidatedSql());
                    executions.incrementAndGet();
                }, s -> {}, s -> saves.incrementAndGet()), run);
        assertEquals(result.getRoute() == RouteDecision.QUERY ? 1 : 0, executions.get());
        assertEquals(1, saves.get());
        verify(knowledge).recall(any());
        verify(catalogs).snapshot("v");
        return result;
    }

    private SqlAgentResult clarify() {
        SqlAgentResult result = new SqlAgentResult();
        result.setProtocolVersion(2);
        result.setStatus(SqlGenerationStatus.CLARIFY);
        result.setMissingFields(List.of("time"));
        return result;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void singleSupplementResumesOnceAndExecutes(boolean useSchema) throws Exception {
        run.setOutputPreference(new OutputPreference(true, true, PreferenceSource.DEFAULT));
        SqlAgentResult ready = new SqlAgentResult();
        ready.setProtocolVersion(2);
        ready.setStatus(SqlGenerationStatus.READY);
        SqlCandidate candidate = new SqlCandidate();
        candidate.setSql("SELECT id FROM a");
        ready.setCandidate(candidate);
        SqlToolRequest tool = useSchema ? schema : business;
        AgentRunState result = invoke(request(tool), ready);
        assertEquals(RouteDecision.QUERY, result.getRoute());
        assertEquals(1, result.getSqlLoopState().getToolCallCount());
        assertEquals(2, result.getSqlLoopState().getModelCallCount());
        verify(model).generate(argThat(input -> input.phase() == SqlLoopState.Phase.AFTER_TOOL
                && input.task().getReleaseVersion().equals("v") && input.toolResults().size() == 1
                && input.toolResults().getFirst().name().equals(tool.name())
                && input.toolResults().getFirst().addedCount() > 0));
    }

    @Test
    void bothToolsThenSuccessfulRepairExecutesOnlyFinalCandidate() throws Exception {
        run.setOutputPreference(new OutputPreference(true, true, PreferenceSource.DEFAULT));
        SqlAgentResult first = new SqlAgentResult();
        first.setProtocolVersion(2);
        first.setStatus(SqlGenerationStatus.READY);
        SqlCandidate wrong = new SqlCandidate();
        wrong.setSql("SELECT id FROM a WHERE id=?");
        first.setCandidate(wrong);
        SqlAgentResult second = new SqlAgentResult();
        second.setProtocolVersion(2);
        second.setStatus(SqlGenerationStatus.READY);
        SqlCandidate fixed = new SqlCandidate();
        fixed.setSql(wrong.getSql());
        SqlParameter id = new SqlParameter();
        id.setType(SqlParameterType.LONG);
        id.setValue("7");
        fixed.setParameters(List.of(id));
        second.setCandidate(fixed);
        AgentRunState result = invoke(request(business, schema), first, second);
        assertEquals(RouteDecision.QUERY, result.getRoute());
        assertEquals(1, executions.get());
        assertEquals(List.of(7L), result.getValidatedSql().parameters());
        assertEquals(3, result.getSqlLoopState().getModelCallCount());
        assertEquals(2, result.getSqlLoopState().getToolCallCount());
        assertEquals(2, result.getSqlLoopState().getGenerationCount());
        assertEquals(1, result.getSqlLoopState().getRepairCount());
        assertNull(result.getSqlLoopState().getPreviousCandidate());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void repairRejectsToolEvenWithoutEarlierSupplement(boolean supplement) throws Exception {
        SqlAgentResult wrong = new SqlAgentResult();
        wrong.setProtocolVersion(2);
        wrong.setStatus(SqlGenerationStatus.READY);
        SqlCandidate candidate = new SqlCandidate();
        candidate.setSql("SELECT id FROM a WHERE id=?");
        wrong.setCandidate(candidate);
        AgentRunState result;
        if (supplement) {
            result = invoke(request(business), wrong, request(schema));
        } else {
            result = invoke(wrong, request(schema));
        }
        assertEquals(supplement ? 3 : 2, result.getSqlLoopState().getModelCallCount());
        assertEquals(1, result.getSqlLoopState().getRepairCount());
        assertEquals(supplement ? 1 : 0, result.getSqlLoopState().getToolCallCount());
        assertEquals("TOOL_ROUND_EXCEEDED", result.getFailureCode());
        assertNull(result.getSqlLoopState().getPreviousCandidate());
        verify(model).generate(argThat(input -> input.phase() == SqlLoopState.Phase.REPAIR
                && input.allowedTools().isEmpty() && input.repairContext() != null && input.knowledge().size() == (supplement ? 2 : 1)));
    }

    @Test
    void oneToolReturnsOnceAndDoesNotExposeOtherTables() throws Exception {
        AgentRunState result = invoke(request(business), clarify());
        assertEquals(RouteDecision.CLARIFY, result.getRoute());
        verify(model, times(2)).generate(any());
        verify(model).generate(argThat(input -> input.phase() == SqlLoopState.Phase.AFTER_TOOL
                && input.allowedTools().isEmpty() && input.knowledge().size() == 2
                && input.catalog().tables().size() == 1 && input.toolResults().size() == 1));
    }

    @Test
    void orderedBatchAndSecondRequestStops() throws Exception {
        AgentRunState result = invoke(request(business, schema), request(business));
        assertEquals("TOOL_ROUND_EXCEEDED", result.getFailureCode());
        InOrder order = inOrder(knowledge, catalogs);
        order.verify(knowledge).searchBusinessKnowledge("v", business.arguments());
        order.verify(catalogs).describeAuthorizedSchema(any(), eq(schema.arguments()));
        verify(model).generate(argThat(i -> i.phase() == SqlLoopState.Phase.AFTER_TOOL
                && i.catalog().tables().containsKey("b") && i.task().getCatalog().equals(i.catalog())));
        assertEquals(2, result.getSqlLoopState().getToolCallCount());
        assertEquals(2, result.getSqlLoopState().getModelCallCount());
    }

    @Test
    void unauthorizedSecondItemRejectsEntireBatch() throws Exception {
        AgentRunState result = invoke(request(business, schema("private")), clarify());
        assertEquals("TOOL_REJECTED", result.getFailureCode());
        verify(knowledge, never()).searchBusinessKnowledge(any(), any());
        assertEquals(0, result.getSqlLoopState().getToolCallCount());
    }

    @Test
    void noDeltaDoesNotReenter() throws Exception {
        AgentRunState result = invoke(request(schema("a")), clarify());
        assertEquals("TOOL_NO_NEW_EVIDENCE", result.getFailureCode());
        verify(model).generate(any());
    }

    @Test
    void failedSecondItemDiscardsFirst() throws Exception {
        doThrow(new IllegalStateException()).when(catalogs).describeAuthorizedSchema(any(),any());
        AgentRunState result = invoke(request(business, schema), clarify());
        assertEquals(RouteDecision.RETRYABLE_FAILURE, result.getRoute());
        assertTrue(result.getSqlToolState().getAdditionalEvidence().isEmpty());
        assertTrue(result.getSqlToolState().getToolResults().isEmpty());
        verify(model).generate(any());
    }

    @Test
    void expiryDuringFirstCallDiscardsBatchAndSkipsSecond() throws Exception {
        run.setStartedNanos(0);
        run.setStartedAt(clock.instant());
        Clock controlled = mock(Clock.class);
        when(controlled.instant()).thenReturn(run.getStartedAt());
        doAnswer(call -> {
            when(controlled.instant()).thenReturn(run.getStartedAt().plusSeconds(44));
            return List.of(new KnowledgeEntry("new","FIELD_DEFINITION","t","b","f",null,true));
        }).when(knowledge).searchBusinessKnowledge(any(), any());
        when(model.generate(any())).thenReturn(request(business, schema));
        new DelegateSqlAgentService(sql, catalogs, controlled).apply(run);
        new ExecuteRetrievalToolService(knowledge, catalogs, owners, controlled).apply(run);
        assertEquals("BUDGET_EXHAUSTED", run.getFailureCode());
        assertEquals(1, run.getSqlLoopState().getToolCallCount());
        assertTrue(run.getSqlToolState().getAdditionalEvidence().isEmpty());
        verify(catalogs, never()).describeAuthorizedSchema(any(), any());
    }

    @Test
    void emptySchemaIncrementStillAllowsNewBusinessEvidence() throws Exception {
        AgentRunState result = invoke(request(schema("a"), business), clarify());
        assertEquals("EMPTY", result.getSqlToolState().getToolResults().getFirst().status());
        assertEquals(2, result.getSqlLoopState().getModelCallCount());
    }

    @Test
    void scopeLimitStopsBeforeResumingModel() throws Exception {
        Map<String, String> types = new LinkedHashMap<>();
        for (int i = 0; i < 150; i++) {
            types.put("c" + i, "long");
        }
        doReturn(new SqlCatalogSnapshot("s", "v", "db", Map.of("a", Set.of("id"), "b", types.keySet()),
                List.of(), Map.of("a", Map.of("id","long"), "b", types))).when(catalogs).snapshot("v");
        AgentRunState result = invoke(request(schema), clarify());
        assertEquals(List.of("scope"), result.getPendingFields());
        assertEquals(RouteDecision.CLARIFY, result.getRoute());
        verify(model).generate(any());
    }

    @Test
    void clipsOptionalDocumentsWithoutDroppingFieldDefinitions() {
        List<KnowledgeEntry> documents = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            String type = i == 0 ? "QUESTION_EXAMPLE" : "FIELD_DEFINITION";
            documents.add(new KnowledgeEntry("id" + i, type, "title", "body", "field", null, true));
        }
        SqlAgentTask task = new SqlAgentTask();
        task.setReleaseVersion("v");
        SqlToolState state = run.getSqlToolState();
        state.setInitialInput(new SqlModelInput(2, task, null, List.of(), documents, List.of(), 3000,
                SqlLoopState.Phase.INITIAL, List.of(), List.of(), null));
        SqlRetrievalBatch batch = new SqlRetrievalBatch(state.getInitialInput());
        KnowledgeEntry added = new KnowledgeEntry("new", "FIELD_DEFINITION", "t","b","f",null,true);
        assertEquals(1, batch.addKnowledge(business, List.of(documents.get(1), added)));
        batch.commit(state, knowledge);
        assertEquals(23, state.getInitialInput().knowledge().size());
        assertFalse(state.getInitialInput().knowledge().contains(documents.getFirst()));
        assertEquals(List.of(added), state.getAdditionalEvidence());
    }

    @Test
    void noModelOrCatalogCallWhenInitialBudgetIsExhausted() {
        run.setStartedNanos(System.nanoTime() - 46_000_000_000L);
        new DelegateSqlAgentService(sql, catalogs, clock).apply(run);
        assertEquals("BUDGET_EXHAUSTED", run.getSqlLoopState().getTerminationReason());
        assertEquals(RouteDecision.RETRYABLE_FAILURE, run.getRoute());
        verifyNoInteractions(model);
        verify(catalogs, never()).snapshot(any());
    }

    @Test
    void rejectsExpiredBatchBeforeDispatch() {
        run.setStartedNanos(System.nanoTime() - 44_000_000_000L);
        run.getSqlLoopState().setModelCallCount(1);
        run.getSqlToolState().setPendingToolCalls(List.of(business));
        new ExecuteRetrievalToolService(knowledge,catalogs,owners,clock).apply(run);
        assertEquals("BUDGET_EXHAUSTED", run.getFailureCode());
        verify(knowledge, never()).searchBusinessKnowledge(any(), any());
    }
}
