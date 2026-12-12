package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import org.springframework.stereotype.Service;

/** 将召回失败显式写入状态，由路由决定精确映射降级或重试。 */
@Service
public class RetrieveKnowledgeService {
    private final AgentKnowledgeService knowledge;
    private final com.commerce.dataagent.service.sql.SqlAgentService sql;
    public RetrieveKnowledgeService(AgentKnowledgeService knowledge) { this(knowledge,null); }
    @org.springframework.beans.factory.annotation.Autowired
    public RetrieveKnowledgeService(AgentKnowledgeService knowledge, com.commerce.dataagent.service.sql.SqlAgentService sql) {
        this.knowledge = knowledge; this.sql=sql;
    }
    /** 图节点 retrieveKnowledge：将同版知识或 SQL 目录召回到本轮状态，供后续解析与校验使用；失败交由路由判断。 */
    public void apply(AgentRunState run) {
        if (run.getSqlMode()) { sql.recall(run); return; }
        try {
            knowledge.recall(run);
        } catch (RuntimeException failure) {
            run.setRetrievalFailed(true);
        }
    }
}
