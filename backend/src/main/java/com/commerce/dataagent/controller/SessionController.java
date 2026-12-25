package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.customer.RegisterRequest;
import com.commerce.dataagent.domain.vo.CsrfTokenVO;
import com.commerce.dataagent.domain.vo.SessionVO;
import com.commerce.dataagent.domain.vo.customer.CustomerProfileVO;
import com.commerce.dataagent.service.customer.CustomerAccountService;
import java.util.NoSuchElementException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SessionController {

    private final CustomerAccountService accounts;

    SessionController(CustomerAccountService accounts) {
        this.accounts = accounts;
    }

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

    /** 公开注册入口，仍校验 CSRF；注册成功后由前端引导登录，不自动建立会话。 */
    @PostMapping("/api/auth/register")
    ResponseEntity<CustomerProfileVO> register(@RequestBody(required = false) RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(accounts.register(request));
    }
}
