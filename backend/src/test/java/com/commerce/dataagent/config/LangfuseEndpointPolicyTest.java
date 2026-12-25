package com.commerce.dataagent.config;

import com.commerce.dataagent.config.LangfuseEndpointPolicy.ExportState;
import com.commerce.dataagent.config.LangfuseEndpointPolicy.InvalidReason;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 可选 Langfuse 接收端门禁：默认关闭、缺配置拒绝且不回显秘密。 */
class LangfuseEndpointPolicyTest {

    private static final String SECRET = "sk-lf-SECRET_PROBE_91fa";

    @Test
    void defaultConfigurationDisablesExportWithoutCredentials() {
        ObservabilityProperties properties = new ObservabilityProperties();

        assertThat(LangfuseEndpointPolicy.evaluate(properties.getLangfuse()).state())
                .isEqualTo(ExportState.DISABLED);
        assertThat(properties.toString()).doesNotContain(SECRET);
    }

    @Test
    void enabledWithoutEndpointOrCredentialsIsRejected() {
        ObservabilityProperties.Langfuse config = new ObservabilityProperties.Langfuse();
        config.setEnabled(true);

        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.MISSING_ENDPOINT);

        config.setEndpoint("https://langfuse.internal/api/public/otlp/v1/traces");
        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.MISSING_CREDENTIALS);

        config.setPublicKey("pk-lf-test");
        config.setSecretKey(SECRET);
        assertThat(LangfuseEndpointPolicy.evaluate(config).state()).isEqualTo(ExportState.ENABLED);
        assertThat(config.toString()).doesNotContain(SECRET);
    }

    @Test
    void plaintextHttpRequiresExplicitLoopbackOptIn() {
        ObservabilityProperties.Langfuse config = valid();
        config.setEndpoint("http://langfuse.internal/api/public/otlp/v1/traces");

        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.UNSUPPORTED_SCHEME);

        config.setAllowInsecureHttp(true);
        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.UNSUPPORTED_ENDPOINT);

        config.setEndpoint("http://127.0.0.1:3000/api/public/otlp/v1/traces");
        assertThat(LangfuseEndpointPolicy.evaluate(config).state()).isEqualTo(ExportState.ENABLED);
    }

    @Test
    void rejectsEmbeddedCredentialsQueryAndNewlineInKeys() {
        ObservabilityProperties.Langfuse config = valid();
        config.setEndpoint("https://user@langfuse.internal/api/public/otlp/v1/traces?token=" + SECRET);
        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.UNSUPPORTED_ENDPOINT);

        config.setEndpoint("https://langfuse.internal/api/public/otlp/v1/traces");
        config.setSecretKey("sk-lf-ok\nX-Evil: " + SECRET);
        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.INVALID_CREDENTIALS);
    }

    @Test
    void boundedExportLimitsAreEnforced() {
        ObservabilityProperties.Langfuse config = valid();
        config.setQueueCapacity(513);
        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.OUT_OF_BOUNDS);

        config.setQueueCapacity(512);
        config.setBatchSize(129);
        assertThat(LangfuseEndpointPolicy.evaluate(config).reason())
                .isEqualTo(InvalidReason.OUT_OF_BOUNDS);
    }

    private ObservabilityProperties.Langfuse valid() {
        ObservabilityProperties.Langfuse config = new ObservabilityProperties.Langfuse();
        config.setEnabled(true);
        config.setEndpoint("https://langfuse.internal/api/public/otlp/v1/traces");
        config.setPublicKey("pk-lf-test");
        config.setSecretKey("sk-lf-test");
        return config;
    }
}
