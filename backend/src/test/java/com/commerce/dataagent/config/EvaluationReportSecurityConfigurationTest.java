package com.commerce.dataagent.config;

import com.commerce.dataagent.controller.evaluation.EvaluationReportController;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationReportComparisonVO;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationReportVO;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.service.evaluation.EvaluationReportService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(EvaluationReportController.class)
@ContextConfiguration(classes = {SecurityConfiguration.class, EvaluationReportController.class,
        EvaluationReportSecurityConfigurationTest.TestSecurity.class})
class EvaluationReportSecurityConfigurationTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class TestSecurity {
    }

    @Autowired MockMvc mvc;
    @MockitoBean AccountMapper accounts;
    @MockitoBean EvaluationReportService service;

    @Test
    void requiresAdminForReportAndComparison() throws Exception {
        mvc.perform(get("/api/admin/evaluation/runs/1/report")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/evaluation/reports/compare?base=1&target=2")).andExpect(status().isUnauthorized());
        for (String role : List.of("OPERATOR", "CUSTOMER")) {
            mvc.perform(get("/api/admin/evaluation/runs/1/report").session(session(role))).andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/evaluation/reports/compare?base=1&target=2").session(session(role))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void adminReadsReportAndComparisonAndMissingRunIs404() throws Exception {
        MockHttpSession session = session("ADMIN");
        EvaluationReportVO report = new EvaluationReportVO();
        report.setQualityStatus("INCOMPLETE");
        EvaluationReportComparisonVO comparison = new EvaluationReportComparisonVO();
        comparison.setComparable(false);
        when(service.report(1L)).thenReturn(report);
        when(service.compare(1L, 2L)).thenReturn(comparison);
        mvc.perform(get("/api/admin/evaluation/runs/1/report").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.qualityStatus").value("INCOMPLETE"));
        mvc.perform(get("/api/admin/evaluation/reports/compare?base=1&target=2").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.comparable").value(false));
        when(service.report(9L)).thenThrow(EvaluationFailure.missing());
        mvc.perform(get("/api/admin/evaluation/runs/9/report").session(session)).andExpect(status().isNotFound());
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
