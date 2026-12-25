package com.commerce.dataagent.config;

import com.commerce.dataagent.config.MediaSecurityTest.TestSecurity;
import com.commerce.dataagent.controller.MediaController;
import com.commerce.dataagent.controller.MediaReadController;
import com.commerce.dataagent.service.media.ImageUploadService;
import com.commerce.dataagent.service.media.MediaCleanupService;
import com.commerce.dataagent.service.media.MediaReadService;
import com.commerce.dataagent.service.media.MediaReadService.MediaContent;
import com.commerce.dataagent.service.media.ProductMediaService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 图片公开读取与后台写入、清理的角色边界。 */
@WebMvcTest(MediaController.class)
@ContextConfiguration(classes = {SecurityConfiguration.class, MediaController.class, MediaReadController.class,
        TestSecurity.class})
class MediaSecurityTest {

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class TestSecurity {
        @Bean
        MediaProperties mediaProperties() {
            return new MediaProperties("target/media-test", 5L * 1024 * 1024, 8192, 20_000_000L, 10);
        }
    }

    @Autowired MockMvc mvc;
    @MockitoBean com.commerce.dataagent.mapper.AccountMapper accounts;
    @MockitoBean ImageUploadService uploads;
    @MockitoBean ProductMediaService productMedia;
    @MockitoBean MediaCleanupService cleanup;
    @MockitoBean MediaReadService media;

    @Test
    void publicMediaReadIsAnonymousAndSendsNoStoreHeaders() throws Exception {
        when(media.read(10L)).thenReturn(new MediaContent(new byte[]{1, 2}, "image/png"));

        mvc.perform(get("/api/media/10"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void customerCannotUploadOrCleanupImages() throws Exception {
        MockHttpSession session = session("CUSTOMER");

        mvc.perform(multipart("/api/admin/business/media").file(
                        new org.springframework.mock.web.MockMultipartFile("file", "a.png", "image/png", new byte[]{1}))
                        .session(session).header(csrf(session).getHeaderName(), csrf(session).getToken()))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/media/10").session(session)
                        .header(csrf(session).getHeaderName(), csrf(session).getToken()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(uploads, cleanup);
    }

    @Test
    void operatorCanUploadButOnlyAdminCanCleanup() throws Exception {
        MockHttpSession operator = session("OPERATOR");
        CsrfToken operatorCsrf = csrf(operator);
        mvc.perform(multipart("/api/admin/business/media").file(
                        new org.springframework.mock.web.MockMultipartFile("file", "a.png", "image/png", new byte[]{1}))
                        .session(operator).header(operatorCsrf.getHeaderName(), operatorCsrf.getToken()))
                .andExpect(status().isOk());
        verify(uploads).upload(anyString(), any(byte[].class), anyString());

        mvc.perform(delete("/api/admin/media/10").session(operator)
                        .header(operatorCsrf.getHeaderName(), operatorCsrf.getToken()))
                .andExpect(status().isForbidden());
        MockHttpSession admin = session("ADMIN");
        CsrfToken adminCsrf = csrf(admin);
        mvc.perform(delete("/api/admin/media/10").session(admin)
                        .header(adminCsrf.getHeaderName(), adminCsrf.getToken()))
                .andExpect(status().isNoContent());
        verify(cleanup).cleanup(anyLong());
    }

    private CsrfToken csrf(MockHttpSession session) throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf").session(session)).andReturn();
        return (CsrfToken) result.getRequest().getAttribute(CsrfToken.class.getName());
    }

    private MockHttpSession session(String role) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("operator-a", "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", context);
        return session;
    }
}
