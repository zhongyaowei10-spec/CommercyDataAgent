package com.commerce.dataagent.job;

import com.commerce.dataagent.config.FailureThrottle;
import com.commerce.dataagent.service.evaluation.EvaluationRunService;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 后台评测任务轮询入口：启动恢复遗留任务、按间隔领取有限并发任务。 */
@Component
@ConditionalOnProperty(prefix = "commerce.evaluation.runs", name = "enabled", havingValue = "true", matchIfMissing = true)
public class EvaluationRunJob {
    private static final String STAGE = "evaluation.poll";
    private static final String ERROR_CODE = "CONTROL_DB_UNAVAILABLE";

    private final EvaluationRunService runs;
    private final FailureThrottle throttle;

    public EvaluationRunJob(EvaluationRunService runs, FailureThrottle throttle) {
        this.runs = runs;
        this.throttle = throttle;
    }

    @Scheduled(fixedDelayString = "${commerce.evaluation.runs.poll-delay:1500}")
    public void poll() {
        long started = System.nanoTime();
        try {
            runs.processNext();
            throttle.recordRecovery(STAGE);
        } catch (RuntimeException unavailable) {
            // 控制库暂不可用时不输出敏感堆栈；下一轮轮询显式重试领取，不重复已领取任务。
            throttle.recordFailure(STAGE, ERROR_CODE, Duration.ofNanos(System.nanoTime() - started).toMillis());
        }
    }
}
