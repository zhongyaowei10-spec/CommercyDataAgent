package com.commerce.dataagent.controller;

import java.util.Arrays;
import java.util.Collections;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SessionControllerTest {

    private final SessionController controller = new SessionController(null);

    @Test
    void sessionUsesFirstRoleAndSkipsNonRoleAuthorities() {
        Authentication authentication = new UsernamePasswordAuthenticationToken("admin", "unused", Arrays.asList(
                new SimpleGrantedAuthority("orders:read"),
                new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("ROLE_OPERATOR")));

        assertEquals("ADMIN", controller.session(authentication).role());
        assertEquals("admin", controller.session(authentication).username());
    }

    @Test
    void sessionWithoutRoleRetainsMissingRoleException() {
        Authentication authentication = new UsernamePasswordAuthenticationToken("user", "unused", Collections.emptyList());

        assertThrows(NoSuchElementException.class, () -> controller.session(authentication));
    }
}
