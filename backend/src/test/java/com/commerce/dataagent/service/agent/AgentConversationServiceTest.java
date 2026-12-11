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
    private void login(String name, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(name, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
