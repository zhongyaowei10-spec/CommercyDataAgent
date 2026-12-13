package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;
import com.commerce.dataagent.domain.dto.agent.*;
import org.springframework.stereotype.Service;
/** 解释分支按需召回；查询知识由专业 SQL Agent 内顺序召回。 */
@Service
public class RetrieveKnowledgeService {
    private final SqlKnowledgeService knowledge;
    public RetrieveKnowledgeService(SqlKnowledgeService knowledge){this.knowledge=knowledge;}
    public void apply(AgentRunState run){
        try {knowledge.recall(run);}
        catch(RuntimeException failure){run.setRetrievalFailed(true);}
        if(run.getRetrievalFailed()) {run.setRoute(RouteDecision.RETRYABLE_FAILURE);run.setMessage("口径知识暂不可用，请重试。");run.setFailureCode("RETRIEVAL_UNAVAILABLE");}
    }
}
