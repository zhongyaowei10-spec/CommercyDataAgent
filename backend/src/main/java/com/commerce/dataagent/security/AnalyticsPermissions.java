package com.commerce.dataagent.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** 在经营查询执行前检查运营或管理员身份。 */
public final class AnalyticsPermissions {
    private AnalyticsPermissions() {
    }

    public static void requireOperatorOrAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()) {
            for (GrantedAuthority authority : authentication.getAuthorities()) {
                if ("ROLE_OPERATOR".equals(authority.getAuthority()) || "ROLE_ADMIN".equals(authority.getAuthority())) {
                    return;
                }
            }
        }
        throw new AccessDeniedException("经营查询需要运营或管理员权限。");
    }

    /** 返回当前运营身份，供按所有权隔离的问数会话使用。 */
    public static String requireOperator() {
        requireOperatorOrAdmin();
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }
}
