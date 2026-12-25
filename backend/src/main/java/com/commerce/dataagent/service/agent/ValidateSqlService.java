package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.integration.SqlDeadline;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.sql.*;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.commerce.dataagent.service.sql.SqlValidationService;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** 整对校验成功才发布候选，任何拒绝都不能沿用入口的 QUERY 决定。 */
@Service
public class ValidateSqlService {
    private final SqlValidationService validation;
    private final ObservationRecorder recorder;

    public ValidateSqlService(SqlValidationService validation) {
        this(validation, null);
    }

    @Autowired
    public ValidateSqlService(SqlValidationService validation, ObservationRecorder recorder) {
        this.validation = validation;
        this.recorder = recorder;
    }

    public void apply(AgentRunState run) {
        try {
            applyInternal(run);
        } finally {
            if (recorder != null) {
                SqlLoopState loop = run.getSqlLoopState();
                recorder.event("sql.validation", Map.of(
                        "commerce.outcome", run.getFailureCode() == null ? "VALIDATED" : "REJECTED",
                        "commerce.status", loop.getNextStep().name(),
                        "commerce.phase", loop.getPhase().name(),
                        "commerce.reason.code", loop.getLastValidationCode() == null
                                ? run.getFailureCode() == null ? "NONE" : run.getFailureCode()
                                : loop.getLastValidationCode(),
                        "commerce.repair.count", loop.getRepairCount()));
            }
        }
    }

    private void applyInternal(AgentRunState run) {
        SqlLoopState loop = run.getSqlLoopState();
        loop.setNextStep(SqlLoopState.NextStep.ANSWER);
        loop.setPreviousCandidate(null);
        run.setSqlValidationFeedback(null);
        if (run.getFailureCode() != null) {
            return;
        }
        try {
            SqlAgentResult result = run.getSqlAgentResult();
            SqlProtocolRules.validateResult(result);
            run.setEvidence(result.getEvidence());
            run.setPendingFields(result.getMissingFields());
            if (result.getStatus() != SqlGenerationStatus.READY) {
                finishNonReady(run, result);
                return;
            }
            ValidatedSqlPair pair;
            int queries = 0;
            if (run.getOutputPreference().getReturnQueryResult()) {
                queries = run.getSqlTask().getConditions().getCompare() ? 2 : 1;
            }
            long elapsed = com.commerce.dataagent.domain.rule.agent.AgentRunTiming.elapsedMillis(run, java.time.Clock.systemUTC());
            long available = 44000L - elapsed - 5000L * queries;
            try (SqlDeadline ignored = SqlDeadline.open(available)) {
                pair = validation.validateAll(run.getSqlTask(), result);
                SqlDeadline.remaining(available);
            } catch (SqlValidationException issue) {
                loop.setLastValidationCode(issue.feedback().getErrorCode());
                loop.setLastValidationTarget(issue.feedback().getTarget());
                if (loop.getPhase() == SqlLoopState.Phase.REPAIR) {
                    String hash = SqlRepairCandidate.fingerprint(result.getCandidate());
                    reject(run, hash.equals(loop.getPreviousCandidateHash()) ? "UNCHANGED_CANDIDATE" : "REPAIR_EXHAUSTED");
                } else if (SqlLoopPolicy.canRepair(loop) && issue.feedback().getRepairable()) {
                    run.setSqlValidationFeedback(issue.feedback());
                    loop.setNextStep(SqlLoopState.NextStep.REPAIR);
                } else {
                    reject(run, "SQL_REJECTED");
                }
                return;
            }
            run.setSqlCandidate(result.getCandidate());
            run.setValidatedSql(pair.current());
            run.setComparisonSql(pair.comparison());
            if (run.getOutputPreference().getReturnQueryResult()) {
                run.setRoute(RouteDecision.QUERY);
                loop.setNextStep(SqlLoopState.NextStep.EXECUTE);
            } else {
                run.setRoute(RouteDecision.SQL_GENERATED);
            }
        } catch (SqlDeadline.Expired expired) {
            reject(run, "BUDGET_EXHAUSTED");
        } catch (IllegalArgumentException rejected) {
            reject(run, "SQL_REJECTED");
        } catch (RuntimeException unavailable) {
            reject(run, "SQL_VALIDATION_UNAVAILABLE");
        }
    }

    private void finishNonReady(AgentRunState run, SqlAgentResult result) {
        switch (result.getStatus()) {
            case CLARIFY:
                run.setRoute(RouteDecision.CLARIFY);
                run.setMessage("请补充" + String.join("、", result.getMissingFields()) + "。");
                break;
            case MISSING_DATA:
                run.setRoute(RouteDecision.MISSING_DATA);
                run.setMessage("缺少必要事实数据：" + String.join("、", result.getMissingFields()) + "，无法计算。");
                break;
            default:
                reject(run, result.getFailureCode() == null ? "SQL_MODEL_FORMAT" : result.getFailureCode());
        }
    }

    static void reject(AgentRunState run, String code) {
        run.getSqlLoopState().setTerminationReason(code);
        run.getSqlLoopState().setNextStep(SqlLoopState.NextStep.ANSWER);
        run.getSqlLoopState().setPreviousCandidate(null);
        run.setSqlAgentResult(null);
        run.setSqlCandidate(null);
        run.setComparisonSql(null);
        run.setValidatedSql(null);
        run.setRoute(RouteDecision.RETRYABLE_FAILURE);
        run.setFailureCode(code);
        run.setMessage("本轮未能生成通过校验的 SQL，请重试。");
    }
}
