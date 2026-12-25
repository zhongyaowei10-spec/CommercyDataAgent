package com.commerce.dataagent.config;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * 校验可选 Langfuse OTLP 接收端配置；只返回受控状态与原因码，不回显端点或凭据。
 *
 * <p>关闭时保证不创建导出器、不访问端点；配置缺失或越界时同样禁用导出，
 * 主业务继续运行，诊断只输出原因码。
 */
public final class LangfuseEndpointPolicy {

    private static final Set<String> LOOPBACK_HOSTS = Set.of("127.0.0.1", "localhost", "::1", "[::1]");

    private LangfuseEndpointPolicy() {
    }

    public enum ExportState {
        DISABLED,
        CONFIG_INVALID,
        ENABLED
    }

    public enum InvalidReason {
        NONE,
        MISSING_ENDPOINT,
        UNSUPPORTED_SCHEME,
        UNSUPPORTED_ENDPOINT,
        MISSING_CREDENTIALS,
        INVALID_CREDENTIALS,
        OUT_OF_BOUNDS
    }

    public record EndpointEvaluation(ExportState state, InvalidReason reason) {
        public boolean exportAllowed() {
            return state == ExportState.ENABLED;
        }
    }

    public static EndpointEvaluation evaluate(ObservabilityProperties.Langfuse config) {
        if (!config.isEnabled()) {
            return new EndpointEvaluation(ExportState.DISABLED, InvalidReason.NONE);
        }
        if (!bounded(config)) {
            return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.OUT_OF_BOUNDS);
        }
        String endpoint = config.getEndpoint() == null ? "" : config.getEndpoint().trim();
        if (endpoint.isEmpty()) {
            return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.MISSING_ENDPOINT);
        }
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException invalid) {
            return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.UNSUPPORTED_ENDPOINT);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ("https".equals(scheme)) {
            // 受控 HTTPS 接收端。
        } else if ("http".equals(scheme) && config.isAllowInsecureHttp()) {
            if (!isLoopback(uri.getHost())) {
                return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.UNSUPPORTED_ENDPOINT);
            }
        } else {
            return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.UNSUPPORTED_SCHEME);
        }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null
                || uri.getFragment() != null || uri.getPort() == 0) {
            return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.UNSUPPORTED_ENDPOINT);
        }
        String publicKey = config.getPublicKey() == null ? "" : config.getPublicKey().trim();
        String secretKey = config.getSecretKey() == null ? "" : config.getSecretKey().trim();
        if (publicKey.isEmpty() || secretKey.isEmpty()) {
            return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.MISSING_CREDENTIALS);
        }
        if (!safeCredential(publicKey) || !safeCredential(secretKey)) {
            return new EndpointEvaluation(ExportState.CONFIG_INVALID, InvalidReason.INVALID_CREDENTIALS);
        }
        return new EndpointEvaluation(ExportState.ENABLED, InvalidReason.NONE);
    }

    private static boolean bounded(ObservabilityProperties.Langfuse config) {
        return config.getTimeoutSeconds() >= 1 && config.getTimeoutSeconds() <= 5
                && config.getQueueCapacity() >= 1 && config.getQueueCapacity() <= 512
                && config.getBatchSize() >= 1 && config.getBatchSize() <= 128
                && config.getScheduleDelaySeconds() >= 1 && config.getScheduleDelaySeconds() <= 10
                && config.getShutdownFlushSeconds() >= 1 && config.getShutdownFlushSeconds() <= 5;
    }

    private static boolean isLoopback(String host) {
        return host != null && LOOPBACK_HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    private static boolean safeCredential(String value) {
        if (value.length() > 256) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x21 || ch > 0x7e) {
                return false;
            }
        }
        return true;
    }
}
