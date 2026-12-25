package com.commerce.dataagent.config;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.integration.observability.ObservationContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * HTTP 入口关联：生成服务端 X-Request-Id、按可信策略提取 traceparent 并在 finally 清理 MDC。
 *
 * <p>不采信用户提交的 X-Request-Id 或未授权来源的 traceparent；无论成功、业务冲突还是异常，
 * 响应都带服务端请求标识，且请求结束后不残留 MDC/Context。
 */
public final class RequestCorrelationFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final ObservationContext observationContext;

    public RequestCorrelationFilter(ObservationContext observationContext) {
        this.observationContext = observationContext;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String requestId = ObservationIdRules.newRequestId();
        Map<String, String> headers = new HashMap<>();
        String traceparent = request.getHeader(ObservationContext.TRACEPARENT_HEADER);
        String trustedSource = request.getHeader(ObservationContext.TRUSTED_SOURCE_HEADER);
        if (traceparent != null) {
            headers.put(ObservationContext.TRACEPARENT_HEADER, traceparent);
        }
        if (trustedSource != null) {
            headers.put(ObservationContext.TRUSTED_SOURCE_HEADER, trustedSource);
        }
        ObservationIdRules.Traceparent parent = observationContext.extractTrustedParent(headers);
        response.setHeader(REQUEST_ID_HEADER, requestId);
        try (ObservationContext.ObservationScope ignored = observationContext.start(requestId, parent, null)) {
            filterChain.doFilter(request, response);
        }
    }
}
