package com.commerce.dataagent.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AnalyticsConfiguration {
    @Bean
    Clock analyticsClock(org.springframework.core.env.Environment environment,
            @org.springframework.beans.factory.annotation.Value("${commerce.evaluation.clock:}") String fixed) {
        if (!fixed.isBlank()) {
            if (!environment.acceptsProfiles(org.springframework.core.env.Profiles.of("evaluation"))) {
                throw new IllegalArgumentException("固定业务时钟仅允许evaluation隔离评测环境。");
            }
            return Clock.fixed(java.time.Instant.parse(fixed),java.time.ZoneOffset.UTC);
        }
        return Clock.systemUTC();
    }
}
