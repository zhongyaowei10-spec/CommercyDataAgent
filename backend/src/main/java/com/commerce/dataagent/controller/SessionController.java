package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.vo.CsrfTokenVO;
import com.commerce.dataagent.domain.vo.SessionVO;
import java.util.NoSuchElementException;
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
        for (GrantedAuthority grantedAuthority : authentication.getAuthorities()) {
            String authority = grantedAuthority.getAuthority();
            if (authority.startsWith("ROLE_")) {
                String role = authority.substring("ROLE_".length());
                return new SessionVO(authentication.getName(), role);
            }
        }
        throw new NoSuchElementException("No value present");
    }
}
