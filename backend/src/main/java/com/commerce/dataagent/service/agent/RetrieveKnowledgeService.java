package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import org.springframework.stereotype.Service;

/** 将召回失败显式写入状态，由路由决定精确映射降级或重试。 */
@Service
public class RetrieveKnowledgeService {
    private final AgentKnowledgeService knowledge;
    public RetrieveKnowledgeService(AgentKnowledgeService knowledge) { this.knowledge = knowledge; }
    public void apply(AgentRunState run) {
        try {
            knowledge.recall(run);
        } catch (RuntimeException failure) {
            run.setRetrievalFailed(true);
        }
    }
}
