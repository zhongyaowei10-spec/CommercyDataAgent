package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.mapper.evaluation.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 服务入口必须在任何持久化之前验证管理员身份及发布状态。 */
class EvaluationDatasetServiceTest {
    private final EvaluationDatasetMapper datasets = mock(EvaluationDatasetMapper.class);
    private final EvaluationDatasetVersionMapper versions = mock(EvaluationDatasetVersionMapper.class);
    private final EvaluationCaseMapper cases = mock(EvaluationCaseMapper.class);
    private final EvaluationDatasetService service = new EvaluationDatasetService(datasets, versions, cases);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void deniesAllServiceEntrypointsForOperatorAndCustomer() {
        for (String role : List.of("OPERATOR", "CUSTOMER")) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    "user", "", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
            assertThrows(AccessDeniedException.class, () -> service.list(20, 0));
            assertThrows(AccessDeniedException.class, () -> service.create(new EvaluationDatasetRequest()));
            assertThrows(AccessDeniedException.class, () -> service.read(1));
            assertThrows(AccessDeniedException.class, () -> service.validate(1));
            assertThrows(AccessDeniedException.class, () -> service.publish(1, new EvaluationVersionActionRequest()));
            assertThrows(AccessDeniedException.class, () -> service.copy(1, new EvaluationVersionActionRequest()));
            assertThrows(AccessDeniedException.class, () -> service.preflight(1, new EvaluationImportRequest()));
            assertThrows(AccessDeniedException.class, () -> service.importCases(1, new EvaluationImportRequest()));
            assertThrows(AccessDeniedException.class, () -> service.saveCase(1, "x", new EvaluationCaseMutationRequest()));
            assertThrows(AccessDeniedException.class, () -> service.deleteCase(1, "x", "a"));
            assertThrows(AccessDeniedException.class, () -> service.deleteDraft(1, "a"));
            assertThrows(AccessDeniedException.class, () -> service.versions(1));
        }
        verifyNoInteractions(datasets, versions, cases);
    }

    @Test void publishedVersionsCannotBeMutatedOrDeleted() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        EvaluationDatasetVersion published = new EvaluationDatasetVersion();
        published.setId(1L); published.setStatus("PUBLISHED"); published.setContentHash("a".repeat(64));
        when(versions.lock(1)).thenReturn(published);
        EvaluationCaseMutationRequest edit = new EvaluationCaseMutationRequest();
        edit.setExpectedHash("a".repeat(64));
        assertThrows(RuntimeException.class, () -> service.saveCase(1, "x", edit));
        assertThrows(RuntimeException.class, () -> service.deleteCase(1, "x", "a".repeat(64)));
        assertThrows(RuntimeException.class, () -> service.deleteDraft(1, "a".repeat(64)));
        verifyNoInteractions(cases);
    }
}
