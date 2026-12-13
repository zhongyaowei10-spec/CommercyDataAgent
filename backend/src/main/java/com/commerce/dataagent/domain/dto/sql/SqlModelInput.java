package com.commerce.dataagent.domain.dto.sql;
import java.util.List;
import com.commerce.dataagent.domain.entity.*;
/** SQL 专业角色完整输入，不接受任意会话 Map。 */
public record SqlModelInput(int protocolVersion,SqlAgentTask task,SqlCatalogSnapshot catalog,List<AnalyticsRule> rules,
        List<KnowledgeEntry> knowledge,List<SqlCoverage> coverage,long remainingMillis,
        SqlLoopState.Phase phase, List<String> allowedTools, List<SqlToolState.Result> toolResults,
        RepairContext repairContext) {
    public record RepairContext(SqlCandidate previousCandidate, SqlValidationFeedback feedback) { }
}
