package com.commerce.dataagent.service;

import com.commerce.dataagent.mapper.AccountMapper;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service("users")
class AccountUserDetailsService implements UserDetailsService {

    private final AccountMapper accounts;

    AccountUserDetailsService(AccountMapper accounts) {
        this.accounts = accounts;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        return accounts.findByUsername(username)
                .map(account -> User.withUsername(account.username())
                        .password(account.passwordHash())
                        .roles(account.role())
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }
}
