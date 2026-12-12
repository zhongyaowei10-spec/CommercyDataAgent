package com.commerce.dataagent.domain.rule.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import java.time.Clock;
import java.time.Duration;

/** 业务日期可冻结，执行预算必须使用进程单调时间。 */
public final class AgentRunTiming {
    private AgentRunTiming() { }
    /** 执行预算计算：优先使用单调时钟统计耗时，避免评测冻结业务时钟后超时失效。 */
    public static long elapsedMillis(AgentRunState run,Clock clock) {
        if (run.getStartedNanos()!=0) { return Math.max(0,(System.nanoTime()-run.getStartedNanos())/1_000_000); }
        return Math.max(0,Duration.between(run.getStartedAt(),clock.instant()).toMillis());
    }
}
