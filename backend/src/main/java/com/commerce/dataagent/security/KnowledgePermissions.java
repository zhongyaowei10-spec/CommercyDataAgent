package com.commerce.dataagent.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.GrantedAuthority;

/** 在读取或修改知识配置前校验管理员身份。 */
public final class KnowledgePermissions {
    private KnowledgePermissions() {
    }

    public static String requireAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()) {
            for (GrantedAuthority authority : authentication.getAuthorities()) {
                if ("ROLE_ADMIN".equals(authority.getAuthority())) {
                    return authentication.getName();
                }
            }
        }
        throw new AccessDeniedException("知识维护需要管理员权限。");
    }
}
