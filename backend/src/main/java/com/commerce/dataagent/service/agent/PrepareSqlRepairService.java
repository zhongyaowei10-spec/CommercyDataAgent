package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.agent.AgentRunTiming;
import com.commerce.dataagent.domain.rule.sql.SqlLoopPolicy;
import com.commerce.dataagent.domain.rule.sql.SqlRepairCandidate;
import java.time.Clock;
import org.springframework.stereotype.Service;

/** 只准备一次修复输入，不调用模型或执行查询。 */
@Service
public class PrepareSqlRepairService {
    private final Clock clock;

    public PrepareSqlRepairService(Clock clock) {
        this.clock = clock;
    }

    public void apply(AgentRunState run) {
        SqlLoopState loop = run.getSqlLoopState();
        loop.setNextStep(SqlLoopState.NextStep.ANSWER);
        if (run.getFailureCode() != null) {
            return;
        }
        if (!SqlLoopPolicy.canRepair(loop) || run.getSqlValidationFeedback() == null
                || !run.getSqlValidationFeedback().getRepairable() || run.getExecutionStatus() != ExecutionStatus.NOT_EXECUTED) {
            ValidateSqlService.reject(run, "REPAIR_EXHAUSTED");
            return;
        }
        int queries = 0;
        if (run.getOutputPreference().getReturnQueryResult()) {
            queries = run.getSqlTask().getConditions().getCompare() ? 2 : 1;
        }
        if (SqlLoopPolicy.modelBudget(AgentRunTiming.elapsedMillis(run, clock), queries) == 0) {
            ValidateSqlService.reject(run, "BUDGET_EXHAUSTED");
            return;
        }
        try {
            SqlCandidate candidate = run.getSqlAgentResult().getCandidate();
            loop.setPreviousCandidateHash(SqlRepairCandidate.fingerprint(candidate));
            loop.setPreviousCandidate(SqlRepairCandidate.redacted(candidate));
        } catch (IllegalArgumentException invalid) {
            ValidateSqlService.reject(run, "SQL_REJECTED");
            return;
        }
        loop.setRepairCount(1);
        loop.setPhase(SqlLoopState.Phase.REPAIR);
        run.setSqlAgentResult(null);
        run.setSqlCandidate(null);
        run.setValidatedSql(null);
        run.setComparisonSql(null);
        run.setSqlResult(null);
        run.setComparisonResult(null);
        run.setMessage(null);
        run.setRoute(RouteDecision.QUERY);
    }
}
