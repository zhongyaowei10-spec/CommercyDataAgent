package com.commerce.dataagent.config;

import com.commerce.dataagent.config.LangfuseEndpointPolicy.ExportState;
import com.commerce.dataagent.integration.observability.ObservationContext;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** 关闭模式启动验证：本地关联可用，不存在外发 exporter，不访问接收端。 */
class ObservabilityDisabledTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(com.commerce.dataagent.mapper.evaluation.DebugSessionAuditMapper.class,
                    () -> org.mockito.Mockito.mock(com.commerce.dataagent.mapper.evaluation.DebugSessionAuditMapper.class))
            .withConfiguration(AutoConfigurations.of(ObservabilityConfiguration.class));

    @Test
    void startsWithLocalCorrelationAndNoExporter() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(ObservationContext.class);
            assertThat(context).hasSingleBean(org.springframework.boot.web.servlet.FilterRegistrationBean.class);
            assertThat(context.getBean(org.springframework.boot.web.servlet.FilterRegistrationBean.class).getFilter())
                    .isInstanceOf(RequestCorrelationFilter.class);
            ObservabilityProperties properties = context.getBean(ObservabilityProperties.class);
            assertThat(properties.getLangfuse().isEnabled()).isFalse();
            assertThat(LangfuseEndpointPolicy.evaluate(properties.getLangfuse()).state())
                    .isEqualTo(ExportState.DISABLED);
            assertThat(context.getBean(OtlpMetadataExporter.class)
                    .selfCheck().state()).isEqualTo(ExportState.DISABLED);
        });
    }

    @Test
    void invalidEnabledConfigStillStartsWithoutExporter() {
        runner.withPropertyValues(
                "commerce.observability.langfuse.enabled=true",
                "commerce.observability.langfuse.endpoint=https://langfuse.internal/api/public/otlp/v1/traces")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ObservabilityProperties properties = context.getBean(ObservabilityProperties.class);
                    assertThat(LangfuseEndpointPolicy.evaluate(properties.getLangfuse()).state())
                            .isEqualTo(ExportState.CONFIG_INVALID);
                    assertThat(context.getBean(OtlpMetadataExporter.class)
                            .selfCheck().state()).isEqualTo(ExportState.CONFIG_INVALID);
                });
    }
}
