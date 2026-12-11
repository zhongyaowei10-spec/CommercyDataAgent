package com.commerce.dataagent.security;

import com.commerce.dataagent.domain.po.AccountCredentialsPO;
import com.commerce.dataagent.mapper.AccountMapper;
import java.util.Optional;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** 将数据库账号转换为 Spring Security 认证用户。 */
@Service("users")
class AccountUserDetailsService implements UserDetailsService {

    private final AccountMapper accountMapper;

    AccountUserDetailsService(AccountMapper accountMapper) {
        this.accountMapper = accountMapper;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        Optional<AccountCredentialsPO> accountResult = accountMapper.findByUsername(username);
        if (accountResult.isEmpty()) {
            throw new UsernameNotFoundException("Account not found");
        }
        AccountCredentialsPO account = accountResult.get();
        return User.withUsername(account.username())
                .password(account.passwordHash())
                .roles(account.role())
                .build();
    }
}
