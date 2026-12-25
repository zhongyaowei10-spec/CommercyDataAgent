package com.commerce.dataagent.config;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.integration.observability.ObservationContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HTTP 入口关联：服务端生成 X-Request-Id、入口安全与异常退出清理。 */
class RequestCorrelationFilterTest {

    private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN = "00f067aa0ba902b7";

    @BeforeEach
    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void generatesServerRequestIdAndCleansMdcAfterChain() throws Exception {
        AtomicReference<Map<String, String>> inside = new AtomicReference<>();
        RequestCorrelationFilter filter = new RequestCorrelationFilter(new ObservationContext(Set.of()));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, "forged\nSECRET_PROBE");
        request.addHeader(ObservationContext.TRACEPARENT_HEADER, "00-" + TRACE + "-" + SPAN + "-01");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> inside.set(MDC.getCopyOfContextMap());

        filter.doFilter(request, response, chain);

        String requestId = response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER);
        assertThat(requestId).isNotBlank();
        assertThat(ObservationIdRules.validId(requestId)).isTrue();
        assertThat(requestId).isNotEqualTo("forged\nSECRET_PROBE");
        assertThat(inside.get()).containsEntry(ObservationContext.MDC_REQUEST_ID, requestId);
        assertThat(inside.get().get(ObservationContext.MDC_TRACE_ID)).hasSize(32);
        assertThat(inside.get().get(ObservationContext.MDC_TRACE_ID)).isNotEqualTo(TRACE);
        assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isNull();
    }

    @Test
    void trustedParentIsExtractedOnlyForConfiguredInternalSource() throws Exception {
        AtomicReference<Map<String, String>> inside = new AtomicReference<>();
        RequestCorrelationFilter filter = new RequestCorrelationFilter(
                new ObservationContext(Set.of("internal-evaluation")));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/score");
        request.addHeader(ObservationContext.TRUSTED_SOURCE_HEADER, "internal-evaluation");
        request.addHeader(ObservationContext.TRACEPARENT_HEADER, "00-" + TRACE + "-" + SPAN + "-01");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> inside.set(MDC.getCopyOfContextMap());

        filter.doFilter(request, response, chain);

        assertThat(inside.get()).containsEntry(ObservationContext.MDC_TRACE_ID, TRACE);
        assertThat(MDC.get(ObservationContext.MDC_TRACE_ID)).isNull();
    }

    @Test
    void cleansMdcWhenDownstreamThrows() {
        RequestCorrelationFilter filter = new RequestCorrelationFilter(new ObservationContext(Set.of()));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            throw new ServletException("downstream failure");
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, chain))
                .isInstanceOf(ServletException.class);
        assertThat(response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER)).isNotBlank();
        assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isNull();
    }
}
