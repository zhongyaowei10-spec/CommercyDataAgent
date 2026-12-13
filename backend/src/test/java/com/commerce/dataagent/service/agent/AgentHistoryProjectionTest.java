package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.*;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AgentHistoryProjectionTest {
    final JsonMapper json=JsonMapper.builder().build();
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void resultOnlyHistoryHidesSqlParametersAndModelExplanationWhileLegacyRemainsReadable() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("operator-a","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AgentConversationMapper mapper=mock(AgentConversationMapper.class);when(mapper.ownerId("operator-a")).thenReturn(1L);
        AgentConversation conversation=new AgentConversation();conversation.setId(1L);conversation.setConfirmedJson("{}");when(mapper.owned(1,1)).thenReturn(conversation);
        AgentRunState run=new AgentRunState();run.setProtocolVersion(1);run.setRoute(RouteDecision.QUERY);run.setOutputPreference(new OutputPreference(false,true,PreferenceSource.UI));
        run.setValidatedSql(new ValidatedSql("SELECT secret FROM hidden",List.of("private-value"),"commerce_query"));
        SqlCandidate c=new SqlCandidate();c.setCalculation("SELECT secret FROM hidden");run.setSqlCandidate(c);run.setMessage("SELECT secret FROM hidden");
        AgentTurn turn=new AgentTurn();turn.setId(2L);turn.setSnapshotJson(json.writeValueAsString(run));turn.setStatus("QUERY");
        when(mapper.turns(1)).thenReturn(List.of(turn));
        AgentConversationService service=new AgentConversationService(mapper,mock(AgentPersistenceService.class),null,Clock.systemUTC());
        String response=json.writeValueAsString(service.detail(1));
        assertFalse(response.contains("secret"));assertFalse(response.contains("private-value"));
        run.setRoute(RouteDecision.RETRYABLE_FAILURE);run.setSqlResult(new SqlResult(List.of(),List.of(),false,Instant.now(),1));turn.setSnapshotJson(json.writeValueAsString(run));
        assertNull(service.detail(1).getTurns().getFirst().getSqlResult(),"失败轮不能把部分结果作为成功答案返回");
        run.setRoute(RouteDecision.CLARIFY);run.setMessage("规则已更新，请重新提问。");turn.setStatus("CLARIFY");turn.setSnapshotJson(json.writeValueAsString(run));
        assertEquals("规则已更新，请重新提问。",service.detail(1).getTurns().getFirst().getMessage());
        run.setProtocolVersion(null);run.setOutputPreference(null);turn.setSnapshotJson(json.writeValueAsString(run));
        assertEquals("SELECT secret FROM hidden",service.detail(1).getTurns().getFirst().getSql());
        turn.setStatus("QUERY");turn.setSnapshotJson("""
            {"route":"QUERY","message":"旧查询结果","validatedSql":{"sql":"SELECT id FROM q_orders","parameters":[],"schema":"commerce_query","outputs":["id"]},
             "sqlResult":{"columns":[],"rows":[],"truncated":false,"executedAt":"2026-12-12T00:00:00Z","durationMs":1}}
            """);
        assertNull(service.detail(1).getTurns().getFirst().getExecutionStatus(),"旧查询不能被新状态默认值标成未执行");
    }

    private AgentTurn persisted(AgentRunState run) {
        AgentConversationMapper mapper = mock(AgentConversationMapper.class);
        AgentConversation conversation = new AgentConversation();
        conversation.setRunToken("run");
        conversation.setConfirmedJson("{}");
        conversation.setPendingJson("[]");
        run.setRunId("run");
        when(mapper.lockOwned(0, 0)).thenReturn(conversation);
        when(mapper.complete(eq(0L), eq("run"), any(), any(), any())).thenReturn(1);
        new AgentPersistenceService(mapper).save(run);
        org.mockito.ArgumentCaptor<AgentTurn> capture = org.mockito.ArgumentCaptor.forClass(AgentTurn.class);
        verify(mapper).insertTurn(capture.capture());
        return capture.getValue();
    }

    @Test
    void persistedSnapshotKeepsOnlySafeSummaryAndDoesNotMutateGraph() {
        AgentRunState run = new AgentRunState();
        run.setProtocolVersion(1);
        run.setRoute(RouteDecision.RETRYABLE_FAILURE);
        run.setFailureCode("REPAIR_EXHAUSTED");
        SqlCandidate raw = new SqlCandidate();
        raw.setSql("SELECT private_candidate FROM rejected");
        raw.setCalculation("private_calculation");
        SqlAgentResult response = new SqlAgentResult();
        response.setCandidate(raw);
        SqlToolRequest tool = new SqlToolRequest("private_id", SqlToolRequest.BUSINESS,
                new SqlToolRequest.Arguments("private_request", List.of("FIELD_DEFINITION"), 1, null, null));
        response.setToolRequests(List.of(tool));
        run.setSqlAgentResult(response);
        run.setSqlCandidate(raw);
        run.getSqlToolState().setPendingToolCalls(List.of(tool));
        run.getSqlToolState().getToolCallRecords().add(new SqlToolState.Call(SqlToolRequest.BUSINESS,"OK",10,2));
        SqlValidationFeedback feedback = new SqlValidationFeedback();
        feedback.setRepairInstruction("private_feedback");
        run.setSqlValidationFeedback(feedback);
        SqlLoopState loop = run.getSqlLoopState();
        loop.setPreviousCandidate(raw);
        loop.setPreviousCandidateHash("private_hash");
        loop.setModelCallCount(3);
        loop.setRepairCount(1);
        loop.setLastValidationTarget(SqlValidationFeedback.Target.COMPARISON);
        loop.setLastValidationCode("BIND_TYPE");
        loop.setTerminationReason("REPAIR_EXHAUSTED");
        SqlAgentTask task = new SqlAgentTask();
        task.setCatalog(new SqlCatalogSnapshot("s","v","db",Map.of("private_table",Set.of("id")),List.of(),Map.of()));
        run.setSqlTask(task);
        run.setSqlCatalog(task.getCatalog());
        String saved = persisted(run).getSnapshotJson();
        assertFalse(saved.contains("private_"));
        tools.jackson.databind.JsonNode snapshot = json.readTree(saved);
        for (String field : List.of("sqlCatalog","sqlTask","sqlAgentResult","sqlCandidate","chatContext","sqlValidationFeedback")) {
            assertFalse(snapshot.has(field), field);
        }
        assertEquals("COMPARISON", snapshot.at("/sqlLoopState/lastValidationTarget").asString());
        assertEquals(3, snapshot.at("/sqlLoopState/modelCallCount").asInt());
        assertEquals("REPAIR_EXHAUSTED", snapshot.at("/sqlLoopState/terminationReason").asString());
        assertEquals(2, snapshot.at("/sqlToolState/toolCallRecords/0/addedCount").asInt());
        assertEquals("OK", snapshot.at("/sqlToolState/toolCallRecords/0/status").asString());
        assertSame(raw, run.getSqlAgentResult().getCandidate());
        assertSame(task.getCatalog(), run.getSqlCatalog());
    }

    /** 模拟回滚读取端只认识既有输出字段，忽略新增摘要。 */
    private record LegacyTurn(Integer protocolVersion, RouteDecision route, ValidatedSql validatedSql,
                              SqlCandidate sqlCandidate, SqlResult sqlResult, OutputPreference outputPreference) { }

    @Test
    void allOutputModesReadOldAndNewSnapshotsWithoutReplayingGraph() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AgentConversationMapper mapper = mock(AgentConversationMapper.class);
        when(mapper.ownerId("operator-a")).thenReturn(1L);
        AgentConversation conversation = new AgentConversation();
        conversation.setId(1L);
        conversation.setConfirmedJson("{}");
        when(mapper.owned(1, 1)).thenReturn(conversation);
        AgentConversationService service = new AgentConversationService(mapper, null, s -> fail("历史不能执行"), Clock.systemUTC());
        AgentRunState run = new AgentRunState();
        run.setProtocolVersion(1);
        run.setValidatedSql(new ValidatedSql("SELECT id FROM a", List.of("secret_bind"), "db"));
        run.setComparisonSql(new ValidatedSql("SELECT id FROM b", List.of("secret_other"), "db"));
        SqlCandidate candidate = new SqlCandidate();
        candidate.setCalculation("口径");
        candidate.setSql("private_unvalidated");
        run.setSqlCandidate(candidate);
        run.setSqlResult(new SqlResult(List.of(), List.of(), false, Instant.now(), 1));
        run.setComparisonResult(run.getSqlResult());
        for (OutputPreference mode : List.of(new OutputPreference(true,false,PreferenceSource.UI),
                new OutputPreference(false,true,PreferenceSource.UI), new OutputPreference(true,true,PreferenceSource.DEFAULT))) {
            run.setOutputPreference(mode);
            run.setRoute(mode.getReturnQueryResult() ? RouteDecision.QUERY : RouteDecision.SQL_GENERATED);
            AgentTurn turn = persisted(run);
            turn.setId(2L);
            assertFalse(turn.getSnapshotJson().contains("private_unvalidated"));
            LegacyTurn legacy = json.readValue(turn.getSnapshotJson(), LegacyTurn.class);
            assertEquals("口径", legacy.sqlCandidate().getCalculation());
            assertEquals("SELECT id FROM a", legacy.validatedSql().sql());
            when(mapper.turns(1)).thenReturn(List.of(turn));
            com.commerce.dataagent.domain.vo.agent.AgentTurnVO view = service.detail(1).getTurns().getFirst();
            assertEquals(mode.getReturnSql(), view.getSql() != null);
            assertEquals(mode.getReturnSql(), view.getComparisonSql() != null);
            assertEquals(mode.getReturnQueryResult(), view.getSqlResult() != null);
            assertEquals(mode.getReturnQueryResult(), view.getComparisonResult() != null);
            if (!mode.getReturnSql()) {
                String body = json.writeValueAsString(view);
                assertFalse(body.contains("SELECT"));
                assertFalse(body.contains("secret_"));
                assertFalse(body.contains("口径"));
            }
        }
        run.setRoute(RouteDecision.RETRYABLE_FAILURE);
        run.setMessage("SELECT failed_candidate");
        AgentTurn failed = persisted(run);
        assertFalse(failed.getSnapshotJson().contains("failed_candidate"));
        failed.setId(3L);
        when(mapper.turns(1)).thenReturn(List.of(failed));
        String failure = json.writeValueAsString(service.detail(1));
        assertFalse(failure.contains("secret_"));
        assertFalse(failure.contains("SELECT"));
    }
}
