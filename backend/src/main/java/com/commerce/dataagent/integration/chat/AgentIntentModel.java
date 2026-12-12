package com.commerce.dataagent.integration.chat;

import com.commerce.dataagent.domain.dto.agent.AgentConditions;
import com.commerce.dataagent.domain.dto.agent.AgentIntentCandidate;
import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import java.util.List;

/** 模型边界仅返回候选条件，不能提交 SQL 或调用经营查询。 */
public interface AgentIntentModel {
    /** 意图模型契约：输入问题、已确认或草稿上下文及证据，返回待验证候选；不保存会话或执行经营查询。 */
    AgentIntentCandidate parse(String question, AgentConditions context, List<AgentEvidenceVO> evidence);
}
