package com.commerce.dataagent.security;

import java.util.List;
import java.util.function.Supplier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

/** 后台评测执行线程临时使用任务发起管理员的隔离身份，不改变 HTTP 会话上下文。 */
public final class EvaluationTaskIdentity {
    private EvaluationTaskIdentity() {
    }

    public static <T> T runAsAdmin(String username, Supplier<T> action) {
        if (username == null || username.isBlank() || username.length() > 100) {
            throw new IllegalArgumentException("评测任务缺少发起管理员身份。");
        }
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(username, "",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }
}
