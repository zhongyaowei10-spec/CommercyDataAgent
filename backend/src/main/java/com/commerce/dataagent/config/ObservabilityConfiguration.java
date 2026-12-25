package com.commerce.dataagent.config;

import com.commerce.dataagent.config.LangfuseEndpointPolicy.EndpointEvaluation;
import com.commerce.dataagent.config.LangfuseEndpointPolicy.ExportState;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.commerce.dataagent.integration.observability.ObservabilityLogEncoder;
import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import com.commerce.dataagent.mapper.evaluation.DebugSessionAuditMapper;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * 观测基础装配：默认只启用本地关联与配置校验，不创建任何外发 exporter。
 *
 * <p>Langfuse 关闭或配置不合法时仅记录安全原因码，不阻断业务启动；
 * 实际 OTLP 导出在独立验收后接入，且必须复用 {@link LangfuseEndpointPolicy} 的门禁。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ObservabilityProperties.class)
public class ObservabilityConfiguration {

    private static final Logger LOGGER = LoggerFactory.getLogger(ObservabilityConfiguration.class);

    @Bean
    ObservationContext observationContext(ObservabilityProperties properties) {
        Set<String> trusted = new LinkedHashSet<>();
        for (String value : properties.getPropagation().getTrustedSources()) {
            if (value != null && !value.isBlank()) {
                trusted.add(value.trim());
            }
        }
        return new ObservationContext(trusted);
    }

    @Bean
    FilterRegistrationBean<RequestCorrelationFilter> requestCorrelationFilter(ObservationContext context) {
        FilterRegistrationBean<RequestCorrelationFilter> registration =
                new FilterRegistrationBean<>(new RequestCorrelationFilter(context));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.addUrlPatterns("/*");
        return registration;
    }

    @Bean
    ObservationRecorder observationRecorder(ObservationContext context) {
        return new ObservationRecorder(context);
    }

    @Bean(destroyMethod = "close")
    OtlpMetadataExporter otlpMetadataExporter(ObservabilityProperties properties,
            ObservationRecorder recorder) {
        return new OtlpMetadataExporter(properties.getLangfuse(), recorder);
    }

    @Bean
    ApplicationRunner observabilitySelfCheck(OtlpMetadataExporter exporter) {
        return args -> {
            OtlpMetadataExporter.Diagnostics diagnostics = exporter.selfCheck();
            LOGGER.info("event=observability_self_check outcome={} state={} sent={} dropped={} lastErrorCode={}",
                    diagnostics.state(), diagnostics.state(), diagnostics.sent(), diagnostics.dropped(),
                    diagnostics.lastErrorCode());
        };
    }

    @Bean
    DebugSessionService debugSessionService(DebugSessionAuditMapper audit) {
        // 5.2 真实接收端保留与删除能力未验证前，正文采集始终禁用。
        return new DebugSessionService(audit, false);
    }

    @Bean
    FailureThrottle failureThrottle() {
        return new FailureThrottle();
    }

    @Bean
    LogRetentionService logRetentionService(ObservabilityProperties properties) {
        return new LogRetentionService(properties.getLog(), Clock.systemUTC(),
                new StructuredRuntimeLogger(
                        org.slf4j.LoggerFactory.getLogger("com.commerce.dataagent.observability"),
                        new ObservabilityLogEncoder()));
    }

    @Bean
    ApplicationRunner logRetentionStartup(LogRetentionService service) {
        return args -> {
            service.cleanup();
            service.applyDebugLease();
        };
    }

    @Bean
    ApplicationRunner observabilityConfigurationGuard(ObservabilityProperties properties) {
        return args -> {
            EndpointEvaluation evaluation = LangfuseEndpointPolicy.evaluate(properties.getLangfuse());
            if (evaluation.state() == ExportState.CONFIG_INVALID) {
                LOGGER.warn("event=observability_export_disabled outcome=REJECTED reason={}", evaluation.reason());
            } else if (evaluation.state() == ExportState.DISABLED) {
                LOGGER.info("event=observability_export_disabled outcome=DISABLED reason=NONE");
            }
        };
    }
}
