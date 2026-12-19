package com.commerce.dataagent.job;

import com.commerce.dataagent.service.evaluation.EvaluationRunService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 后台评测任务轮询入口：启动恢复遗留任务、按间隔领取有限并发任务。 */
@Component
@ConditionalOnProperty(prefix = "commerce.evaluation.runs", name = "enabled", havingValue = "true", matchIfMissing = true)
public class EvaluationRunJob {
    private final EvaluationRunService runs;

    public EvaluationRunJob(EvaluationRunService runs) {
        this.runs = runs;
    }

    @Scheduled(fixedDelayString = "${commerce.evaluation.runs.poll-delay:1500}")
    public void poll() {
        try {
            runs.processNext();
        } catch (RuntimeException unavailable) {
            // 任务控制库暂不可用时不输出敏感堆栈；下一轮轮询显式重试领取，不重复已领取任务。
        }
    }
}
