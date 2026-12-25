package com.commerce.dataagent.config;

import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** 后台故障首次 WARN、60 秒汇总、恢复 INFO 与空闲静默。 */
class FailureThrottleTest {

    private static final Instant START = Instant.parse("2026-12-24T10:00:00Z");
    private static final String STAGE = "evaluation.poll";
    private static final String CODE = "CONTROL_DB_UNAVAILABLE";

    @Test
    void firstFailureWarnsAndRepeatedFailuresAreSummarizedEverySixtySeconds() {
        StructuredRuntimeLogger logger = mock(StructuredRuntimeLogger.class);
        MutableClock clock = new MutableClock(START);
        FailureThrottle throttle = new FailureThrottle(logger, clock);

        throttle.recordFailure(STAGE, CODE, 12);
        verify(logger).warn(eq("job.failure_first"), eq("DEGRADED"), eq(CODE), eq(12L), any());

        for (int i = 0; i < 5; i++) {
            throttle.recordFailure(STAGE, CODE, 5);
        }
        verify(logger, times(1)).warn(eq("job.failure_first"), any(), any(), anyLong(), any());
        verify(logger, never()).warn(eq("job.failure_summary"), any(), any(), anyLong(), any());

        clock.advance(Duration.ofSeconds(60));
        throttle.recordFailure(STAGE, CODE, 6);
        ArgumentCaptor<Map<String, ?>> summary = ArgumentCaptor.forClass(Map.class);
        verify(logger).warn(eq("job.failure_summary"), eq("DEGRADED"), eq(CODE), eq(6L), summary.capture());
        assertThat(summary.getValue().get("failureCount")).isEqualTo(7L);
        assertThat(summary.getValue().get("windowSeconds")).isEqualTo(60L);

        throttle.recordRecovery(STAGE);
        verify(logger).info(eq("job.recovered"), eq("RECOVERED"), eq(0L), any());
    }

    @Test
    void idlePollingAndDuplicateRecoveryEmitNothing() {
        StructuredRuntimeLogger logger = mock(StructuredRuntimeLogger.class);
        FailureThrottle throttle = new FailureThrottle(logger, new MutableClock(START));

        throttle.recordRecovery(STAGE);
        verifyNoInteractions(logger);
    }

    @Test
    void recoveryIncludesAffectedWindowAndNoSecret() {
        StructuredRuntimeLogger logger = mock(StructuredRuntimeLogger.class);
        MutableClock clock = new MutableClock(START);
        FailureThrottle throttle = new FailureThrottle(logger, clock);

        throttle.recordFailure(STAGE, CODE, 1);
        clock.advance(Duration.ofSeconds(95));
        throttle.recordRecovery(STAGE);

        ArgumentCaptor<Map<String, ?>> recovered = ArgumentCaptor.forClass(Map.class);
        verify(logger).info(eq("job.recovered"), eq("RECOVERED"), eq(0L), recovered.capture());
        assertThat(recovered.getValue().get("affectedSeconds")).isEqualTo(95L);
        assertThat(recovered.getValue().toString()).doesNotContain("SECRET");
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration delta) {
            now = now.plus(delta);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
