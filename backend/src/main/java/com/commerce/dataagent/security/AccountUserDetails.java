package com.commerce.dataagent.security;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * 携带凭据版本的登录主体。登录会话保存登录当时的版本，
 * 后续认证请求据此核对，账号改密后旧会话立即失效。
 */
public final class AccountUserDetails implements UserDetails, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String username;
    private final String passwordHash;
    private final String role;
    private final int credentialsVersion;

    public AccountUserDetails(String username, String passwordHash, String role, int credentialsVersion) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
        this.credentialsVersion = credentialsVersion;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    public int getCredentialsVersion() {
        return credentialsVersion;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    /** 不输出密码哈希与凭据版本，避免进入日志或异常信息。 */
    @Override
    public String toString() {
        return "AccountUserDetails[username=" + username + ", role=" + role + "]";
    }
}
