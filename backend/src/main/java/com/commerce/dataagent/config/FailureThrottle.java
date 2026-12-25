package com.commerce.dataagent.config;

import com.commerce.dataagent.integration.observability.ObservabilityLogEncoder;
import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.slf4j.LoggerFactory;

/**
 * 后台任务故障限频：首次 WARN、同类持续故障每 60 秒最多汇总一次、恢复 INFO。
 *
 * <p>只记录受控阶段与错误码，不改变任务领取或业务重试语义；空闲轮询不输出。
 */
public final class FailureThrottle {

    public static final Duration SUMMARY_WINDOW = Duration.ofSeconds(60);

    private final StructuredRuntimeLogger logger;
    private final Clock clock;
    private String activeStage;
    private Instant firstFailureAt;
    private Instant lastSummaryAt;
    private long pendingFailures;

    public FailureThrottle() {
        this(new StructuredRuntimeLogger(
                LoggerFactory.getLogger("com.commerce.dataagent.observability"),
                new ObservabilityLogEncoder()), Clock.systemUTC());
    }

    public FailureThrottle(StructuredRuntimeLogger logger, Clock clock) {
        this.logger = logger;
        this.clock = clock;
    }

    public synchronized void recordFailure(String stage, String errorCode, long durationMs) {
        Instant now = clock.instant();
        if (activeStage == null || !activeStage.equals(stage)) {
            if (activeStage != null) {
                logger.info("job.recovered", "RECOVERED", 0,
                        Map.of("stage", activeStage, "failureCount", pendingFailures));
            }
            activeStage = stage;
            firstFailureAt = now;
            lastSummaryAt = now;
            pendingFailures = 1;
            logger.warn("job.failure_first", "DEGRADED", errorCode, durationMs,
                    Map.of("stage", stage, "failureCount", pendingFailures));
            return;
        }
        pendingFailures++;
        if (!now.isBefore(lastSummaryAt.plus(SUMMARY_WINDOW))) {
            logger.warn("job.failure_summary", "DEGRADED", errorCode, durationMs,
                    Map.of("stage", stage, "failureCount", pendingFailures,
                            "windowSeconds", SUMMARY_WINDOW.toSeconds()));
            lastSummaryAt = now;
            pendingFailures = 0;
        }
    }

    public synchronized void recordRecovery(String stage) {
        if (activeStage == null || !activeStage.equals(stage)) {
            return;
        }
        long durationSeconds = Duration.between(firstFailureAt, clock.instant()).getSeconds();
        logger.info("job.recovered", "RECOVERED", 0,
                Map.of("stage", stage, "failureCount", pendingFailures,
                        "affectedSeconds", Math.max(0L, durationSeconds)));
        activeStage = null;
        firstFailureAt = null;
        lastSummaryAt = null;
        pendingFailures = 0;
    }
}
