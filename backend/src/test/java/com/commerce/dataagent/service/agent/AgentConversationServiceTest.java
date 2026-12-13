package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentTurnRequest;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AgentConversationServiceTest {
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @Test
    void customerAndOtherOperatorCannotReachGraphOrReadHistoricalSnapshots() {
        AgentConversationMapper mapper = mock(AgentConversationMapper.class);
        AgentPersistenceService persistence = mock(AgentPersistenceService.class);
        AgentConversationService service = new AgentConversationService(mapper, persistence, null, Clock.systemUTC());
        AgentTurnRequest request = new AgentTurnRequest(); request.setQuestion("本周实付");
        login("customer-a", "CUSTOMER");
        assertThrows(AccessDeniedException.class, () -> service.ask(1, request));
        assertThrows(AccessDeniedException.class, () -> service.detail(1));
        verifyNoInteractions(mapper, persistence);
        login("operator-b", "OPERATOR");
        when(mapper.ownerId("operator-b")).thenReturn(7L);
        assertThrows(AccessDeniedException.class, () -> service.ask(1, request));
        assertThrows(AccessDeniedException.class, () -> service.retry(1, 1));
        verifyNoInteractions(persistence);
    }
    @Test void retryKeepsOriginalCutoffEvenWhenIntentFailedBeforeBusinessResolution() {
        login("operator-a","OPERATOR");
        AgentConversationMapper mapper=mock(AgentConversationMapper.class);AgentPersistenceService persistence=mock(AgentPersistenceService.class);
        when(mapper.ownerId("operator-a")).thenReturn(7L);
        com.commerce.dataagent.domain.entity.AgentConversation conversation=new com.commerce.dataagent.domain.entity.AgentConversation();conversation.setId(1L);conversation.setConfirmedJson("{}");conversation.setPendingJson("[]");
        when(mapper.owned(1,7)).thenReturn(conversation);when(persistence.claim(eq(1L),eq(7L),anyString())).thenReturn(conversation);
        com.commerce.dataagent.domain.dto.agent.AgentRunState previous=new com.commerce.dataagent.domain.dto.agent.AgentRunState();
        java.time.Instant cutoff=java.time.Instant.parse("2026-12-11T04:00:00Z");previous.setStartedAt(cutoff);
        com.commerce.dataagent.domain.entity.AgentTurn original=new com.commerce.dataagent.domain.entity.AgentTurn();original.setId(10L);original.setQuestion("本周实付");original.setStatus("RETRYABLE_FAILURE");original.setSnapshotJson(tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(previous));
        when(mapper.turn(1,10)).thenReturn(original);
        com.commerce.dataagent.domain.entity.AgentTurn result=new com.commerce.dataagent.domain.entity.AgentTurn();result.setId(20L);result.setSnapshotJson("{}");when(mapper.turn(1,20)).thenReturn(result);
        java.util.concurrent.atomic.AtomicReference<java.time.Instant> actual=new java.util.concurrent.atomic.AtomicReference<>();
        AgentConversationService service=new AgentConversationService(mapper,persistence,state->{actual.set(state.getSqlAsOf());state.setTurnId(20L);return state;},Clock.systemUTC());
        service.retry(1,10);assertEquals(cutoff,actual.get());
    }
    private void login(String name, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(name, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
