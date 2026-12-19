package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.config.AgentGraphConfiguration;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.mapper.evaluation.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationPrecisionTest {
    private final String amount="123456789012345678.99";

    @AfterEach void clear(){SecurityContextHolder.clearContext();}

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void graphRoundTripKeepsExactDecimal(boolean evaluation) throws Exception {
        AgentRunState run=new AgentRunState();run.setRoute(RouteDecision.SQL_GENERATED);
        if(evaluation){run.setEvaluationContext(new EvaluationRunContext());}
        run.setSqlResult(new SqlResult(List.of(new SqlColumn("value","DECIMAL","CNY")),
                List.of(List.of(new BigDecimal(amount))),false,Instant.EPOCH,1));
        AgentRunState restored=AgentGraphConfiguration.invoke(AgentGraphConfiguration.compile(
                s->{},s->{},s->{},s->{},s->{},s->{},s->{},s->{},s->{},s->{},s->{}),run);
        assertEquals(amount,new BigDecimal(restored.getSqlResult().rows().getFirst().getFirst().toString()).toPlainString());
    }

    @Test void isolatedHistoryProjectionUsesExactResultMapper() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        com.commerce.dataagent.mapper.AgentConversationMapper mapper=mock(com.commerce.dataagent.mapper.AgentConversationMapper.class);
        when(mapper.ownerId("admin")).thenReturn(5L);
        com.commerce.dataagent.domain.entity.AgentConversation conversation=new com.commerce.dataagent.domain.entity.AgentConversation();
        conversation.setId(1L);conversation.setOwnerId(5L);conversation.setMode("SQL");conversation.setConfirmedJson("{}");
        when(mapper.owned(1,5)).thenReturn(conversation);
        com.commerce.dataagent.domain.entity.AgentTurn turn=new com.commerce.dataagent.domain.entity.AgentTurn();
        turn.setStatus("QUERY");turn.setSnapshotJson("{\"protocolVersion\":1,\"route\":\"QUERY\",\"sqlResult\":{\"columns\":[],\"rows\":[["+amount+"]],\"truncated\":false,\"executedAt\":\"1970-01-01T00:00:00Z\",\"durationMs\":1}}");
        when(mapper.turns(1)).thenReturn(List.of(turn));
        com.commerce.dataagent.service.agent.AgentConversationService reader=new com.commerce.dataagent.service.agent.AgentConversationService(
                mapper,mock(com.commerce.dataagent.service.agent.AgentPersistenceService.class),state->state,java.time.Clock.systemUTC());
        Object value=reader.detail(1).getTurns().getFirst().getSqlResult().rows().getFirst().getFirst();
        assertEquals(amount,new BigDecimal(value.toString()).toPlainString());
    }

    @Test void completedAttemptReadbackDoesNotRoundMoneyOrReexecute() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        EvaluationRunMapper runs=mock(EvaluationRunMapper.class);
        EvaluationRunSampleMapper samples=mock(EvaluationRunSampleMapper.class);
        EvaluationAttemptMapper attempts=mock(EvaluationAttemptMapper.class);
        EvaluationBaselineRegistryService registry=mock(EvaluationBaselineRegistryService.class);
        EvaluationExecutionPersistenceService writes=mock(EvaluationExecutionPersistenceService.class);
        EvaluationRun run=new EvaluationRun();run.setId(1L);when(runs.findById(1)).thenReturn(run);
        EvaluationRunSample sample=new EvaluationRunSample();sample.setRunId(1L);when(samples.findById(2)).thenReturn(sample);
        EvaluationAttempt attempt=new EvaluationAttempt();attempt.setRunId(1L);attempt.setSampleId(2L);
        attempt.setKind("EXECUTION");attempt.setStatus("COMPLETED");
        attempt.setSnapshotJson("{\"mode\":\"FULL_AGENT\",\"answer\":{\"sqlResult\":{\"columns\":[],\"rows\":[["+amount+"]],\"truncated\":false,\"executedAt\":\"1970-01-01T00:00:00Z\",\"durationMs\":1}},\"retrievalRecordCount\":0,\"path\":[],\"modelCalls\":1,\"toolCalls\":0,\"repairs\":0}");
        when(attempts.findById(3)).thenReturn(attempt);
        EvaluationExecutionService service=new EvaluationExecutionService(registry,mock(EvaluationDatasetVersionMapper.class),
                mock(EvaluationCaseMapper.class),runs,samples,attempts,writes);
        Object result=service.execute(1,2,3).answer().getSqlResult().rows().getFirst().getFirst();
        assertEquals(amount,new BigDecimal(result.toString()).toPlainString());
        verifyNoInteractions(registry,writes);
    }
}
