package com.commerce.dataagent.security;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AnalyticsPermissionsTest {
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_OPERATOR", "ROLE_ADMIN"})
    void acceptsAuthenticatedOperatorAndAdmin(String role) {
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                "user", "unused", List.of(new SimpleGrantedAuthority(role)));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        assertDoesNotThrow(AnalyticsPermissions::requireOperatorOrAdmin);
    }

    @Test
    void rejectsMissingAuthenticationWithOriginalMessage() {
        AccessDeniedException failure = assertThrows(
                AccessDeniedException.class, AnalyticsPermissions::requireOperatorOrAdmin);

        assertEquals("经营查询需要运营或管理员权限。", failure.getMessage());
    }

    @Test
    void rejectsAuthenticatedCustomer() {
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                "customer", "unused", List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        assertThrows(AccessDeniedException.class, AnalyticsPermissions::requireOperatorOrAdmin);
    }

    @Test
    void rejectsUnauthenticatedOperator() {
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                "operator", "unused", List.of(new SimpleGrantedAuthority("ROLE_OPERATOR")));
        authentication.setAuthenticated(false);
        SecurityContextHolder.getContext().setAuthentication(authentication);

        assertThrows(AccessDeniedException.class, AnalyticsPermissions::requireOperatorOrAdmin);
    }
}
