package com.commerce.dataagent.security;

import com.commerce.dataagent.domain.po.AccountCredentialsPO;
import com.commerce.dataagent.mapper.AccountMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccountUserDetailsServiceTest {

    private final AccountMapper accountMapper = mock(AccountMapper.class);
    private final AccountUserDetailsService users = new AccountUserDetailsService(accountMapper);

    @Test
    void accountRetainsStoredPasswordRoleAndCredentialsVersion() {
        AccountCredentialsPO account = new AccountCredentialsPO("admin", "{bcrypt}stored-hash", "ADMIN", 3);
        when(accountMapper.findByUsername("admin")).thenReturn(Optional.of(account));

        UserDetails user = users.loadUserByUsername("admin");

        assertEquals("admin", user.getUsername());
        assertEquals("{bcrypt}stored-hash", user.getPassword());
        assertEquals("ROLE_ADMIN", user.getAuthorities().iterator().next().getAuthority());
        assertEquals(1, user.getAuthorities().size());
        assertEquals(3, assertInstanceOf(AccountUserDetails.class, user).getCredentialsVersion());
    }

    @Test
    void missingAccountRetainsAuthenticationException() {
        when(accountMapper.findByUsername("missing")).thenReturn(Optional.empty());

        UsernameNotFoundException failure = assertThrows(UsernameNotFoundException.class,
                () -> users.loadUserByUsername("missing"));

        assertEquals("Account not found", failure.getMessage());
    }
}
