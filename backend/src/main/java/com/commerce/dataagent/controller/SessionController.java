package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.vo.CsrfTokenVO;
import com.commerce.dataagent.domain.vo.SessionVO;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {

    @GetMapping("/api/auth/csrf")
    CsrfTokenVO csrf(CsrfToken token) {
        return new CsrfTokenVO(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/api/auth/session")
    SessionVO session(Authentication authentication) {
        String role = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .findFirst()
                .orElseThrow();
        return new SessionVO(authentication.getName(), role);
    }
}
