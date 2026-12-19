package com.commerce.dataagent.domain.vo.evaluation;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import java.util.List;

/** 只返回实际答案与过程摘要，召回明细存于评测专用表。 */
public record EvaluationExecutionResult(String mode, AgentTurnVO answer, int retrievalRecordCount,
        List<String> path, int modelCalls, int toolCalls, int repairs) {
}
