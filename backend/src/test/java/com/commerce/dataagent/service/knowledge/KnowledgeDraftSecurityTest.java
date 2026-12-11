package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.rule.analytics.AnalyticsRules;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KnowledgeDraftSecurityTest {
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void draftRuleAccessRequiresAdminBeforeCallingMapper() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeDraftService service = new KnowledgeDraftService(mapper, mock(AnalyticsMapper.class),
                new AnalyticsRules(), mock(AnalyticsService.class));
        assertThrows(AccessDeniedException.class, () -> service.validatedRules(1));
        verifyNoInteractions(mapper);
    }
}
