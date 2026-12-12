package com.commerce.dataagent.config;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationClockTest {
    @Test void fixedClockRequiresExplicitEvaluationProfile() {
        AnalyticsConfiguration configuration=new AnalyticsConfiguration();
        StandardEnvironment environment=new StandardEnvironment();
        assertThrows(IllegalArgumentException.class,()->configuration.analyticsClock(environment,"2026-12-12T04:00:00Z"));
        environment.setActiveProfiles("evaluation");
        assertEquals(Instant.parse("2026-12-12T04:00:00Z"),configuration.analyticsClock(environment,"2026-12-12T04:00:00Z").instant());
    }
}
