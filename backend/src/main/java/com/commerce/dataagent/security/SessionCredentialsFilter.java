package com.commerce.dataagent.security;

import com.commerce.dataagent.mapper.AccountMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 核对登录会话保存的凭据版本与账号当前版本。
 * 账号改密后版本递增，其他浏览器或本浏览器遗留的旧会话在下一个请求即失效并要求重新登录，
 * 不依赖分布式会话设施。
 */
public class SessionCredentialsFilter extends OncePerRequestFilter {

    private final AccountMapper accountMapper;

    public SessionCredentialsFilter(AccountMapper accountMapper) {
        this.accountMapper = accountMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AccountUserDetails details) {
            Optional<Integer> currentVersion = accountMapper.findCredentialsVersion(details.getUsername());
            if (currentVersion.isEmpty() || currentVersion.get() != details.getCredentialsVersion()) {
                SecurityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                // 继续处理：公开入口（CSRF、登录、注册）必须仍可用，受保护接口由授权返回 401。
                // 直接写 401 会让被失效的浏览器无法取得新的 CSRF 令牌而永远无法重新登录。
            }
        }
        chain.doFilter(request, response);
    }
}
