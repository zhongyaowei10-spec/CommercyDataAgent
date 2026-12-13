package com.commerce.dataagent.service.sql;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.ValidatedSql;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SqlExecutionServiceTest {
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void currentDatabaseIdentityIsRecheckedBeforeAnyQuery() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("operator-a","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AgentConversationMapper conversations=mock(AgentConversationMapper.class);SqlCatalogService catalogs=mock(SqlCatalogService.class);ReadOnlyQueryClient client=mock(ReadOnlyQueryClient.class);
        AgentRunState run=new AgentRunState();run.setOwnerName("operator-a");run.setOwnerId(3);run.setConversationId(1);run.setRunId("run");run.setStartedAt(Instant.now());run.setValidatedSql(new ValidatedSql("SELECT id FROM q_orders",List.of(),"commerce_query"));
        assertThrows(AccessDeniedException.class,()->new SqlExecutionService(catalogs,client,Clock.systemUTC(),conversations).execute(run));
        verifyNoInteractions(client,catalogs);
    }

    @Test void comparisonFailureKeepsCompletedPrimaryExecutionForInternalAudit() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("operator-a","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AgentConversationMapper conversations=mock(AgentConversationMapper.class);when(conversations.ownerId("operator-a")).thenReturn(3L);
        com.commerce.dataagent.domain.entity.AgentConversation conversation=new com.commerce.dataagent.domain.entity.AgentConversation();conversation.setRunToken("run");when(conversations.owned(1,3)).thenReturn(conversation);
        SqlCatalogService catalogs=mock(SqlCatalogService.class);ReadOnlyQueryClient client=mock(ReadOnlyQueryClient.class);
        com.commerce.dataagent.domain.dto.sql.SqlResult primary=new com.commerce.dataagent.domain.dto.sql.SqlResult(List.of(),List.of(),false,Instant.parse("2026-12-12T00:00:00Z"),1);
        when(client.execute(any(),anyLong())).thenReturn(primary).thenThrow(new IllegalStateException("comparison timeout"));
        AgentRunState run=new AgentRunState();run.setOwnerName("operator-a");run.setOwnerId(3);run.setConversationId(1);run.setRunId("run");run.setStartedAt(Instant.now());run.setRoute(RouteDecision.QUERY);
        run.setSqlCandidate(new com.commerce.dataagent.domain.dto.sql.SqlCandidate());run.setValidatedSql(new ValidatedSql("SELECT id FROM q_orders",List.of(),"commerce_query"));run.setComparisonSql(run.getValidatedSql());
        new SqlExecutionService(catalogs,client,Clock.systemUTC(),conversations).execute(run);
        assertEquals(RouteDecision.RETRYABLE_FAILURE,run.getRoute());assertEquals(ExecutionStatus.FAILED,run.getExecutionStatus());
        verify(client, times(2)).execute(any(), eq(5000L));
        assertEquals(primary,run.getSqlResult(),"已完成的实际执行必须留在内部快照供审计");
    }
}
