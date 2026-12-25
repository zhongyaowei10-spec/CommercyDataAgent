package com.commerce.dataagent.service.customer;

import com.commerce.dataagent.domain.dto.customer.PasswordChangeRequest;
import com.commerce.dataagent.domain.dto.customer.ProfileUpdateRequest;
import com.commerce.dataagent.domain.dto.customer.RegisterRequest;
import com.commerce.dataagent.domain.po.AccountCredentialsPO;
import com.commerce.dataagent.domain.po.AccountProfilePO;
import com.commerce.dataagent.domain.vo.customer.CustomerProfileVO;
import com.commerce.dataagent.exception.CustomerFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 注册、资料与密码维护的服务规则，密码哈希不进入任何返回对象。 */
class CustomerAccountServiceTest {

    private final AccountMapper accounts = mock(AccountMapper.class);
    private final PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private final CustomerAccountService service = new CustomerAccountService(accounts, encoder);

    @Test
    void registrationCreatesCustomerOnlyAndStoresEncodedPassword() {
        when(accounts.insertCustomer(eq("new-customer"), anyString(), eq("小橙"))).thenReturn(42L);

        CustomerProfileVO created = service.register(
                new RegisterRequest("new-customer", "Commerce123!", " 小橙 ", null));

        assertEquals("new-customer", created.username());
        assertEquals("小橙", created.nickname());
        assertEquals("CUSTOMER", created.role());
        verify(accounts).insertCustomerProfile(42L);
        verify(accounts).insertCustomer(eq("new-customer"), anyString(), eq("小橙"));
    }

    @Test
    void registrationRejectsRoleInjectionAndInvalidInput() {
        assertThrows(CustomerFailure.class, () -> service.register(
                new RegisterRequest("new-customer", "Commerce123!", null, "ADMIN")));
        assertThrows(CustomerFailure.class, () -> service.register(
                new RegisterRequest("new-customer", "Commerce123!", null, "operator")));
        assertThrows(CustomerFailure.class, () -> service.register(
                new RegisterRequest("ab", "Commerce123!", null, null)));
        assertThrows(CustomerFailure.class, () -> service.register(
                new RegisterRequest("new-customer", "short", null, null)));
        assertThrows(CustomerFailure.class, () -> service.register(null));
        verify(accounts, never()).insertCustomer(anyString(), anyString(), any());
        verify(accounts, never()).insertCustomerProfile(anyLong());
    }

    @Test
    void duplicateUsernameBecomesConflictWithoutCreatingProfile() {
        when(accounts.insertCustomer(anyString(), anyString(), any()))
                .thenThrow(new DuplicateKeyException("uq_account_username_folded"));

        CustomerFailure failure = assertThrows(CustomerFailure.class, () -> service.register(
                new RegisterRequest("Customer-A", "Commerce123!", null, null)));

        assertEquals(409, failure.getStatusCode().value());
        verify(accounts, never()).insertCustomerProfile(anyLong());
    }

    @Test
    void profileOnlyExposesOwnNonSensitiveFields() {
        when(accounts.findProfile("customer-a")).thenReturn(Optional.of(
                new AccountProfilePO(1L, "customer-a", "小橙", "CUSTOMER", 2)));

        CustomerProfileVO profile = service.profile("customer-a");

        assertEquals("customer-a", profile.username());
        assertEquals("小橙", profile.nickname());
        assertEquals("CUSTOMER", profile.role());
    }

    @Test
    void profileRejectsAccountsThatAreNotCustomers() {
        when(accounts.findProfile("operator-a")).thenReturn(Optional.of(
                new AccountProfilePO(3L, "operator-a", null, "OPERATOR", 1)));

        assertThrows(CustomerFailure.class, () -> service.profile("operator-a"));
        assertThrows(CustomerFailure.class, () -> service.updateProfile("operator-a",
                new ProfileUpdateRequest("改名")));
    }

    @Test
    void nicknameCanBeChangedAndCleared() {
        when(accounts.findProfile("customer-a")).thenReturn(Optional.of(
                new AccountProfilePO(1L, "customer-a", "旧昵称", "CUSTOMER", 1)));
        when(accounts.updateNickname("customer-a", "新昵称")).thenReturn(1);
        when(accounts.updateNickname("customer-a", null)).thenReturn(1);

        assertEquals("新昵称", service.updateProfile("customer-a", new ProfileUpdateRequest(" 新昵称 ")).nickname());
        assertNull(service.updateProfile("customer-a", new ProfileUpdateRequest("   ")).nickname());
        assertThrows(CustomerFailure.class,
                () -> service.updateProfile("customer-a", new ProfileUpdateRequest("n".repeat(51))));
    }

    @Test
    void passwordChangeRequiresCorrectCurrentPasswordAndBumpsCredentialsVersion() {
        String hash = encoder.encode("CommerceDemo123!");
        when(accounts.findByUsername("customer-a")).thenReturn(Optional.of(
                new AccountCredentialsPO("customer-a", hash, "CUSTOMER", 4)));
        when(accounts.updatePassword(eq("customer-a"), anyString(), eq(4))).thenReturn(1);

        service.changePassword("customer-a", new PasswordChangeRequest("CommerceDemo123!", "Commerce456!"));

        verify(accounts).updatePassword(eq("customer-a"), anyString(), eq(4));
    }

    @Test
    void passwordChangeRejectsWrongCurrentPasswordInvalidNewPasswordAndLostRace() {
        String hash = encoder.encode("CommerceDemo123!");
        when(accounts.findByUsername("customer-a")).thenReturn(Optional.of(
                new AccountCredentialsPO("customer-a", hash, "CUSTOMER", 4)));

        assertThrows(CustomerFailure.class, () -> service.changePassword("customer-a",
                new PasswordChangeRequest("WrongPassword1!", "Commerce456!")));
        assertThrows(CustomerFailure.class, () -> service.changePassword("customer-a",
                new PasswordChangeRequest(null, "Commerce456!")));
        assertThrows(CustomerFailure.class, () -> service.changePassword("customer-a",
                new PasswordChangeRequest("CommerceDemo123!", "short")));
        assertThrows(CustomerFailure.class, () -> service.changePassword("customer-a", null));

        when(accounts.updatePassword(eq("customer-a"), anyString(), anyInt())).thenReturn(0);
        CustomerFailure conflict = assertThrows(CustomerFailure.class, () -> service.changePassword("customer-a",
                new PasswordChangeRequest("CommerceDemo123!", "Commerce456!")));
        assertEquals(409, conflict.getStatusCode().value());
    }

    @Test
    void passwordChangeRejectsAccountsThatAreNotCustomers() {
        when(accounts.findByUsername("operator-a")).thenReturn(Optional.of(
                new AccountCredentialsPO("operator-a", encoder.encode("CommerceDemo123!"), "OPERATOR", 1)));

        assertThrows(CustomerFailure.class, () -> service.changePassword("operator-a",
                new PasswordChangeRequest("CommerceDemo123!", "Commerce456!")));
        verify(accounts, never()).updatePassword(anyString(), anyString(), anyInt());
    }

    @Test
    void encodedPasswordIsNeverReturnedToCallers() {
        when(accounts.insertCustomer(eq("new-customer"), anyString(), any())).thenReturn(7L);

        CustomerProfileVO created = service.register(new RegisterRequest("new-customer", "Commerce123!", null, null));

        assertTrue(created.toString().contains("new-customer"));
        assertTrue(!created.toString().contains("Commerce123!"));
        assertTrue(!created.toString().contains("bcrypt"));
    }
}
