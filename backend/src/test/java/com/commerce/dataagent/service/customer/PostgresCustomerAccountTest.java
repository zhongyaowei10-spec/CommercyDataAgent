package com.commerce.dataagent.service.customer;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.customer.PasswordChangeRequest;
import com.commerce.dataagent.domain.dto.customer.ProfileUpdateRequest;
import com.commerce.dataagent.domain.dto.customer.RegisterRequest;
import com.commerce.dataagent.domain.po.AccountCredentialsPO;
import com.commerce.dataagent.domain.vo.customer.CustomerProfileVO;
import com.commerce.dataagent.exception.CustomerFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 使用真实 PostgreSQL 验证注册、资料与密码维护的落库行为，不使用外层事务回滚。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_storefront_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_STOREFRONT_IT", matches = "true")
class PostgresCustomerAccountTest {

    @Autowired CustomerAccountService accounts;
    @Autowired AccountMapper accountMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcTemplate jdbc;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private String createdUsername;

    @AfterEach
    void cleanup() {
        if (createdUsername == null) {
            return;
        }
        jdbc.update("DELETE FROM commerce.customer_profiles WHERE customer_id IN "
                + "(SELECT id FROM commerce.accounts WHERE lower(username) = lower(?))", createdUsername);
        jdbc.update("DELETE FROM commerce.accounts WHERE lower(username) = lower(?)", createdUsername);
        createdUsername = null;
    }

    @Test
    void registrationPersistsCustomerOnlyWithProfileRow() {
        String username = "reg-" + suffix;
        createdUsername = username;

        CustomerProfileVO created = accounts.register(new RegisterRequest(username, "Commerce123!", " 小橙 ", null));

        assertEquals("CUSTOMER", created.role());
        assertEquals("小橙", created.nickname());
        assertEquals("CUSTOMER", jdbc.queryForObject(
                "SELECT account_role FROM commerce.accounts WHERE lower(username) = lower(?)", String.class, username));
        assertEquals("CUST-" + jdbc.queryForObject(
                        "SELECT id FROM commerce.accounts WHERE lower(username) = lower(?)", Long.class, username),
                jdbc.queryForObject("SELECT customer_code FROM commerce.customer_profiles p "
                        + "JOIN commerce.accounts a ON a.id = p.customer_id WHERE lower(a.username) = lower(?)",
                        String.class, username));
    }

    @Test
    void duplicateUsernameDifferingOnlyByCaseIsRejectedAndKeepsSingleAccount() {
        String username = "dup-" + suffix;
        createdUsername = username;
        accounts.register(new RegisterRequest(username, "Commerce123!", null, null));

        CustomerFailure conflict = assertThrows(CustomerFailure.class, () -> accounts.register(
                new RegisterRequest(username.toUpperCase(java.util.Locale.ROOT), "Commerce123!", null, null)));

        assertEquals(409, conflict.getStatusCode().value());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM commerce.accounts WHERE lower(username) = lower(?)",
                Integer.class, username));
    }

    @Test
    void roleInjectionIsRejectedWithoutCreatingAnyAccount() {
        String username = "role-" + suffix;

        assertThrows(CustomerFailure.class, () -> accounts.register(
                new RegisterRequest(username, "Commerce123!", null, "ADMIN")));

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM commerce.accounts WHERE lower(username) = lower(?)",
                Integer.class, username));
    }

    @Test
    void storedPasswordIsHashedAndLoginLookupStaysCaseInsensitive() {
        String username = "hash-" + suffix;
        createdUsername = username;
        accounts.register(new RegisterRequest(username, "Commerce123!", null, null));

        Optional<AccountCredentialsPO> found = accountMapper.findByUsername(username.toUpperCase(java.util.Locale.ROOT));

        assertTrue(found.isPresent());
        String hash = found.get().passwordHash();
        assertNotEquals("Commerce123!", hash);
        assertFalse(hash.contains("Commerce123!"));
        assertTrue(passwordEncoder.matches("Commerce123!", hash));
        assertEquals("CUSTOMER", found.get().role());
        assertEquals(1, found.get().credentialsVersion());
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM commerce.customer_profiles p JOIN commerce.accounts a ON a.id = p.customer_id "
                        + "WHERE lower(a.username) = lower(?)", Integer.class, username));
    }

    @Test
    void nicknameUpdatesPersistAndCannotExceedLimit() {
        String username = "nick-" + suffix;
        createdUsername = username;
        accounts.register(new RegisterRequest(username, "Commerce123!", "旧昵称", null));

        assertEquals("新昵称", accounts.updateProfile(username, new ProfileUpdateRequest(" 新昵称 ")).nickname());
        assertEquals("新昵称", accounts.profile(username).nickname());
        assertNull(accounts.updateProfile(username, new ProfileUpdateRequest("   ")).nickname());
        assertNull(accounts.profile(username).nickname());
        assertThrows(CustomerFailure.class,
                () -> accounts.updateProfile(username, new ProfileUpdateRequest("n".repeat(51))));
    }

    @Test
    void passwordChangeBumpsCredentialsVersionAndRejectsWrongCurrentPassword() {
        String username = "pwd-" + suffix;
        createdUsername = username;
        accounts.register(new RegisterRequest(username, "Commerce123!", null, null));

        assertThrows(CustomerFailure.class, () -> accounts.changePassword(username,
                new PasswordChangeRequest("WrongPassword1!", "Commerce456!")));
        assertEquals(1, accountMapper.findCredentialsVersion(username).orElseThrow());

        accounts.changePassword(username, new PasswordChangeRequest("Commerce123!", "Commerce456!"));

        assertEquals(2, accountMapper.findCredentialsVersion(username).orElseThrow());
        String hash = accountMapper.findByUsername(username).orElseThrow().passwordHash();
        assertTrue(passwordEncoder.matches("Commerce456!", hash));
        assertFalse(passwordEncoder.matches("Commerce123!", hash));
    }

    @Test
    void staleCredentialsVersionCannotChangePasswordAgain() {
        String username = "race-" + suffix;
        createdUsername = username;
        accounts.register(new RegisterRequest(username, "Commerce123!", null, null));
        accounts.changePassword(username, new PasswordChangeRequest("Commerce123!", "Commerce456!"));

        int updated = accountMapper.updatePassword(username, "{bcrypt}ignored", 1);

        assertEquals(0, updated);
        assertEquals(2, accountMapper.findCredentialsVersion(username).orElseThrow());
        assertTrue(passwordEncoder.matches("Commerce456!",
                accountMapper.findByUsername(username).orElseThrow().passwordHash()));
    }

    @Test
    void concurrentDuplicateRegistrationCreatesExactlyOneAccount() throws Exception {
        String username = "conc-" + suffix;
        createdUsername = username;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Future<Object> first = pool.submit(() -> {
                start.await(30, java.util.concurrent.TimeUnit.SECONDS);
                return registerOutcome(username, "Commerce123!");
            });
            java.util.concurrent.Future<Object> second = pool.submit(() -> {
                start.await(30, java.util.concurrent.TimeUnit.SECONDS);
                return registerOutcome(username.toUpperCase(java.util.Locale.ROOT), "Commerce123!");
            });
            start.countDown();
            Object firstOutcome = first.get(30, java.util.concurrent.TimeUnit.SECONDS);
            Object secondOutcome = second.get(30, java.util.concurrent.TimeUnit.SECONDS);
            long created = List.of(firstOutcome, secondOutcome).stream().filter("CREATED"::equals).count();
            long conflicts = List.of(firstOutcome, secondOutcome).stream()
                    .filter(outcome -> Integer.valueOf(409).equals(outcome)).count();
            assertEquals(1, created, "并发重复注册必须只有一次成功，实际结果：" + firstOutcome + "/" + secondOutcome);
            assertEquals(1, conflicts, "失败的一方必须返回用户名冲突，实际结果：" + firstOutcome + "/" + secondOutcome);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM commerce.accounts WHERE lower(username) = lower(?)",
                Integer.class, username));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM commerce.customer_profiles p JOIN commerce.accounts a ON a.id = p.customer_id "
                        + "WHERE lower(a.username) = lower(?)", Integer.class, username));
    }

    /** 把并发任务的结果归一为「成功」或 HTTP 状态码，便于断言恰好一次成功。 */
    private Object registerOutcome(String username, String password) {
        try {
            accounts.register(new RegisterRequest(username, password, null, null));
            return "CREATED";
        } catch (CustomerFailure failure) {
            return failure.getStatusCode().value();
        } catch (RuntimeException failure) {
            return failure.getClass().getSimpleName();
        }
    }
}
