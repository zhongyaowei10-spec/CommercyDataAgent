package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import java.time.Clock;
import java.time.Duration;
import org.springframework.stereotype.Service;

/** 记录耗时并提交独立轮次快照，所有可回答分支汇入此节点。 */
@Service
public class SaveTurnService {
    private final AgentPersistenceService persistence;
    private final Clock clock;
    public SaveTurnService(AgentPersistenceService persistence, Clock clock) {
        this.persistence = persistence; this.clock = clock;
    }
    /** 图节点 saveTurn：计算本轮耗时并委托短事务保存轮次快照；会话条件是否推进由持久化服务按路线决定。 */
    public void apply(AgentRunState run) {
        run.setDurationMs(com.commerce.dataagent.domain.rule.agent.AgentRunTiming.elapsedMillis(run,clock));
        persistence.save(run);
    }
}
