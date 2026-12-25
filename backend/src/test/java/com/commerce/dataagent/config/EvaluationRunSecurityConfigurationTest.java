package com.commerce.dataagent.config;

import com.commerce.dataagent.controller.evaluation.EvaluationRunController;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationRunVO;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.service.evaluation.EvaluationRunService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

@WebMvcTest(EvaluationRunController.class)
@ContextConfiguration(classes = {SecurityConfiguration.class, EvaluationRunController.class,
        EvaluationRunSecurityConfigurationTest.TestSecurity.class})
class EvaluationRunSecurityConfigurationTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class TestSecurity {
    }

    @Autowired MockMvc mvc;
    @MockitoBean AccountMapper accounts;
    @MockitoBean EvaluationRunService service;

    @BeforeEach
    void resetServiceInteractions() {
        clearInvocations(service);
    }

    @Test
    void requiresAdminBeforeRunResourcesAreUsed() throws Exception {
        mvc.perform(get("/api/admin/evaluation/runs")).andExpect(status().isUnauthorized());
        for (String role : List.of("OPERATOR", "CUSTOMER")) {
            mvc.perform(get("/api/admin/evaluation/runs").session(session(role))).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/evaluation/runs").session(session(role)).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/evaluation/runs/1/cancel").session(session(role))).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/evaluation/runs/1/retry").session(session(role))).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/evaluation/runs/1/rescore").session(session(role))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void adminRunOperationsRequireCsrfAndMapStructuredErrors() throws Exception {
        MockHttpSession session = session("ADMIN");
        EvaluationRunVO run = new EvaluationRunVO();
        run.setId(1L);
        run.setStatus("QUEUED");
        when(service.create(any())).thenReturn(run);
        when(service.list(20, 0)).thenReturn(List.of(run));
        when(service.read(1)).thenReturn(run);
        when(service.cancel(1)).thenReturn(run);
        when(service.retry(1)).thenReturn(run);
        when(service.rescore(1)).thenReturn(run);
        mvc.perform(post("/api/admin/evaluation/runs").session(session).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        MvcResult get = mvc.perform(get("/api/admin/evaluation/runs").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("QUEUED")).andReturn();
        CsrfToken csrf = (CsrfToken) get.getRequest().getAttribute(CsrfToken.class.getName());
        mvc.perform(post("/api/admin/evaluation/runs").session(session)
                        .header(csrf.getHeaderName(), csrf.getToken())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(1));
        mvc.perform(get("/api/admin/evaluation/runs/1").session(session)).andExpect(status().isOk());
        mvc.perform(post("/api/admin/evaluation/runs/1/retry").session(session)
                        .header(csrf.getHeaderName(), csrf.getToken()))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/admin/evaluation/runs/1/cancel").session(session)
                        .header(csrf.getHeaderName(), csrf.getToken()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/evaluation/runs/1/rescore").session(session)
                        .header(csrf.getHeaderName(), csrf.getToken()))
                .andExpect(status().isOk());
        when(service.read(9)).thenThrow(EvaluationFailure.missing());
        mvc.perform(get("/api/admin/evaluation/runs/9").session(session)).andExpect(status().isNotFound());
        assertTrue(get.getResponse().getContentAsString().contains("QUEUED"));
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
