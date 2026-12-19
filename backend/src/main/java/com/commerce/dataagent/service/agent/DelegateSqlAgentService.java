package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.integration.SqlDeadline;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.agent.AgentRunTiming;
import com.commerce.dataagent.service.sql.*;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import com.commerce.dataagent.domain.rule.sql.SqlLoopPolicy;
import java.time.Clock;
import java.util.ArrayList;
import org.springframework.stereotype.Service;
/** 主图唯一委派入口，传入固定任务，不转交会话或执行权限。 */
@Service
public class DelegateSqlAgentService {
    private final SqlAgentService sql;private final SqlCatalogService catalogs;private final Clock clock;
    public DelegateSqlAgentService(SqlAgentService sql,SqlCatalogService catalogs,Clock clock){this.sql=sql;this.catalogs=catalogs;this.clock=clock;}
    public void apply(AgentRunState run) {
        SqlLoopState loop = run.getSqlLoopState();
        loop.setNextStep(SqlLoopState.NextStep.ANSWER);
        if (run.getFailureCode() != null) {
            return;
        }
        int queries = 0;
        if (run.getOutputPreference().getReturnQueryResult()) {
            queries = run.getResolved().getCompare() ? 2 : 1;
        }
        long initial = SqlLoopPolicy.modelBudget(AgentRunTiming.elapsedMillis(run, clock), queries);
        try (SqlDeadline ignored = SqlDeadline.open(initial)) {
            if (run.getSqlTask() == null) {
                run.setSqlTask(freezeTask(run));
            }
            SqlAgentTask task = run.getSqlTask();
            long budget = SqlLoopPolicy.modelBudget(AgentRunTiming.elapsedMillis(run, clock), queries);
            if (budget == 0) {
                run.setFailureCode("BUDGET_EXHAUSTED");
                run.setRoute(RouteDecision.RETRYABLE_FAILURE);
                run.setMessage("本轮预算已耗尽，请重试。");
                return;
            }
            task.setRemainingMillis(SqlDeadline.remaining(budget));
            if (run.getEvaluationContext() == null) {
                run.setSqlAgentResult(sql.generate(task, run.getSqlLoopState(), run.getSqlToolState(),
                        run.getSqlValidationFeedback()));
            } else {
                run.setSqlAgentResult(sql.generate(task, run.getSqlLoopState(), run.getSqlToolState(),
                        run.getSqlValidationFeedback(), run.getEvaluationContext()));
            }
            SqlDeadline.remaining(budget);
            SqlAgentResult result = run.getSqlAgentResult();
            if (result.getStatus() == SqlGenerationStatus.NEED_TOOL) {
                run.getSqlToolState().setPendingToolCalls(result.getToolRequests());
                run.setSqlAgentResult(null);
                loop.setNextStep(SqlLoopState.NextStep.TOOL);
            } else {
                loop.setNextStep(SqlLoopState.NextStep.VALIDATE);
            }
        } catch (SqlDeadline.Expired expired) {
            ValidateSqlService.reject(run, "BUDGET_EXHAUSTED");
        } catch (RuntimeException unavailable) {
            run.setFailureCode("SQL_DEPENDENCY_UNAVAILABLE");
            run.setRoute(RouteDecision.RETRYABLE_FAILURE);
            run.setMessage("SQL生成依赖暂不可用，请重试。");
        } finally {
            if (loop.getPhase() == SqlLoopState.Phase.REPAIR) {
                loop.setPreviousCandidate(null);
                run.setSqlValidationFeedback(null);
            }
        }
    }

    private SqlAgentTask freezeTask(AgentRunState run) {
        SqlCatalogSnapshot catalog = catalogs.snapshot(run.getReleaseVersion());
        run.setSchemaVersion(catalog.version());
        run.setSqlCatalog(catalog);
        SqlAgentTask task = new SqlAgentTask();
        task.setProtocolVersion(1);
        task.setRunId(run.getRunId());
        task.setQuestion(run.getQuestion());
        task.setConditions(AgentRoutingRules.copy(run.getResolved()));
        task.setFilters(new ArrayList<>(task.getConditions().getFilters()));
        task.setGoal(task.getConditions().getMetric() == null ? run.getQuestion() : task.getConditions().getMetric());
        task.setReleaseVersion(run.getReleaseVersion());
        task.setSchemaVersion(catalog.version());
        task.setCatalog(catalog);
        task.setAsOf(run.getSqlAsOf());
        task.setHistory(new ArrayList<>(run.getChatContext().getMessages()));
        return task;
    }
}
