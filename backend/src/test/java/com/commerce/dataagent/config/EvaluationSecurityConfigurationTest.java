package com.commerce.dataagent.config;

import com.commerce.dataagent.controller.evaluation.EvaluationDatasetController;

import com.commerce.dataagent.config.SecurityConfiguration;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.service.evaluation.EvaluationDatasetService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

/** 使用真实安全过滤链检查评测入口和 CSRF，不触发模型、数据库或索引。 */
@WebMvcTest(EvaluationDatasetController.class)
@org.springframework.test.context.ContextConfiguration(classes={SecurityConfiguration.class, EvaluationDatasetController.class, EvaluationSecurityConfigurationTest.TestSecurity.class})
class EvaluationSecurityConfigurationTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class TestSecurity { }

    @Autowired MockMvc mvc;
    @MockitoBean AccountMapper accounts;
    @MockitoBean EvaluationDatasetService service;

    @Test void requiresAdminBeforeDatasetResourcesAreReadOrWritten() throws Exception {
        mvc.perform(get("/api/admin/evaluation/datasets")).andExpect(status().isUnauthorized());
        for (String role : List.of("OPERATOR", "CUSTOMER")) {
            mvc.perform(get("/api/admin/evaluation/datasets").session(session(role))).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/evaluation/datasets").session(session(role)).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test void adminCanReadButMutationRequiresCsrfAndValidationIsStructured() throws Exception {
        MockHttpSession session = session("ADMIN");
        when(service.list(20,0)).thenReturn(List.of());
        mvc.perform(get("/api/admin/evaluation/datasets").session(session)).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(post("/api/admin/evaluation/datasets").session(session).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        MvcResult get = mvc.perform(get("/api/admin/evaluation/datasets").session(session)).andReturn();
        CsrfToken csrf = (CsrfToken) get.getRequest().getAttribute(CsrfToken.class.getName());
        String token = csrf.getToken();
        when(service.create(any())).thenThrow(EvaluationFailure.invalid(
                List.of(new EvaluationValidationIssue("name", "REQUIRED", "名称必填"))));
        mvc.perform(post("/api/admin/evaluation/datasets").session(session)
                .header(csrf.getHeaderName(), token).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.issues[0].path").value("name"));
        verify(service).create(any());
    }

    private MockHttpSession session(String role) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("user", "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", context);
        return session;
    }
}
