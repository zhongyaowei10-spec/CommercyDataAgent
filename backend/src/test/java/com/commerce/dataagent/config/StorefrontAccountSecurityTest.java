package com.commerce.dataagent.config;

import com.commerce.dataagent.controller.CustomerAccountController;
import com.commerce.dataagent.controller.CustomerAddressController;
import com.commerce.dataagent.controller.SessionController;
import com.commerce.dataagent.domain.dto.customer.RegisterRequest;
import com.commerce.dataagent.domain.vo.customer.CustomerAddressVO;
import com.commerce.dataagent.domain.vo.customer.CustomerProfileVO;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.security.AccountUserDetails;
import com.commerce.dataagent.service.customer.CustomerAccountService;
import com.commerce.dataagent.service.customer.CustomerAddressService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 使用真实安全过滤链检查顾客账号、地址入口的公开边界、CSRF 与会话凭据版本失效。 */
@WebMvcTest(CustomerAccountController.class)
@ContextConfiguration(classes = {SecurityConfiguration.class, CustomerAccountController.class,
        CustomerAddressController.class, SessionController.class,
        StorefrontAccountSecurityTest.TestSecurity.class})
class StorefrontAccountSecurityTest {

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class TestSecurity {
    }

    @Autowired MockMvc mvc;
    @MockitoBean AccountMapper accounts;
    @MockitoBean CustomerAccountService accountService;
    @MockitoBean CustomerAddressService addressService;

    @Test
    void anonymousAndNonCustomerCannotReachCustomerResources() throws Exception {
        mvc.perform(get("/api/customer/profile")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/customer/addresses")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/customer/profile").session(session("OPERATOR"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/customer/addresses").session(session("ADMIN"))).andExpect(status().isForbidden());
        verifyNoInteractions(accountService, addressService);
    }

    @Test
    void customerCanReadOwnProfileAndAddresses() throws Exception {
        when(accountService.profile("customer-a")).thenReturn(new CustomerProfileVO("customer-a", "小橙", "CUSTOMER"));
        when(addressService.list("customer-a")).thenReturn(List.of());

        mvc.perform(get("/api/customer/profile").session(session("CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("customer-a"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.credentialsVersion").doesNotExist());
        mvc.perform(get("/api/customer/addresses").session(session("CUSTOMER"))).andExpect(status().isOk());
    }

    @Test
    void registrationIsPublicForPostOnlyAndStillRequiresCsrf() throws Exception {
        when(accountService.register(any(RegisterRequest.class)))
                .thenReturn(new CustomerProfileVO("new-customer", null, "CUSTOMER"));

        mvc.perform(post("/api/auth/register").contentType("application/json")
                        .content("{\"username\":\"new-customer\",\"password\":\"Commerce123!\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(accountService);

        MockHttpSession session = new MockHttpSession();
        CsrfToken csrf = csrfToken(session);
        mvc.perform(post("/api/auth/register").session(session)
                        .header(csrf.getHeaderName(), csrf.getToken())
                        .contentType("application/json")
                        .content("{\"username\":\"new-customer\",\"password\":\"Commerce123!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));

        mvc.perform(get("/api/auth/register").session(session)).andExpect(status().is4xxClientError());
        mvc.perform(put("/api/auth/register").session(session).header(csrf.getHeaderName(), csrf.getToken())
                .contentType("application/json").content("{}")).andExpect(status().is4xxClientError());
    }

    @Test
    void staleCredentialVersionInvalidatesTheSessionBeforeBusinessAccess() throws Exception {
        MockHttpSession session = accountSession(1);
        when(accounts.findCredentialsVersion("customer-a")).thenReturn(Optional.of(2));

        mvc.perform(get("/api/customer/profile").session(session)).andExpect(status().isUnauthorized());

        verifyNoInteractions(accountService);
    }

    @Test
    void staleSessionCanStillStartANewLogin() throws Exception {
        MockHttpSession session = accountSession(1);
        when(accounts.findCredentialsVersion("customer-a")).thenReturn(Optional.of(2));

        mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk());

        verifyNoInteractions(accountService);
    }

    @Test
    void matchingCredentialVersionKeepsTheSessionUsable() throws Exception {
        MockHttpSession session = accountSession(2);
        when(accounts.findCredentialsVersion("customer-a")).thenReturn(Optional.of(2));
        when(accountService.profile("customer-a")).thenReturn(new CustomerProfileVO("customer-a", null, "CUSTOMER"));

        mvc.perform(get("/api/customer/profile").session(session)).andExpect(status().isOk());
    }

    @Test
    void removedAccountInvalidatesTheSession() throws Exception {
        MockHttpSession session = accountSession(1);
        when(accounts.findCredentialsVersion(anyString())).thenReturn(Optional.empty());

        mvc.perform(get("/api/customer/profile").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void customerWritesRequireCsrf() throws Exception {
        MockHttpSession session = session("CUSTOMER");
        when(accounts.findCredentialsVersion("customer-a")).thenReturn(Optional.empty());

        mvc.perform(post("/api/customer/addresses").session(session)
                        .contentType("application/json")
                        .content("{\"recipient\":\"张小橙\",\"phone\":\"13800138000\",\"street\":\"深圳市\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(addressService);
    }

    @Test
    void customerAddressWriteReachesServiceWithServerSideOwner() throws Exception {
        MockHttpSession session = session("CUSTOMER");
        CsrfToken csrf = csrfToken(session);
        when(addressService.create(anyString(), any())).thenReturn(new CustomerAddressVO(9L, "张小橙", "13800138000",
                "深圳市南山区 1 号", true, 1, java.time.Instant.EPOCH, java.time.Instant.EPOCH));

        mvc.perform(post("/api/customer/addresses").session(session)
                        .header(csrf.getHeaderName(), csrf.getToken())
                        .contentType("application/json")
                        .content("{\"recipient\":\"张小橙\",\"phone\":\"13800138000\",\"street\":\"深圳市南山区 1 号\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(9));
    }

    private CsrfToken csrfToken(MockHttpSession session) throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf").session(session)).andReturn();
        return (CsrfToken) result.getRequest().getAttribute(CsrfToken.class.getName());
    }

    private MockHttpSession session(String role) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("customer-a", "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", context);
        return session;
    }

    private MockHttpSession accountSession(int credentialsVersion) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        AccountUserDetails details = new AccountUserDetails("customer-a", "{bcrypt}hash", "CUSTOMER", credentialsVersion);
        context.setAuthentication(new UsernamePasswordAuthenticationToken(details, "",
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", context);
        return session;
    }
}
