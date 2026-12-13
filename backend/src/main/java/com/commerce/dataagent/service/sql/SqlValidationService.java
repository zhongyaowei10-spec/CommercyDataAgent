package com.commerce.dataagent.service.sql;
import com.commerce.dataagent.domain.dto.agent.AgentConditions;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.sql.*;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import java.util.*;
import org.springframework.stereotype.Service;
/** 独立的确定性 AST、目录、参数和已发布口径证明；只生成也必须通过。 */
@Service
public class SqlValidationService {
    private final SqlPolicy policy;
    private final PublishedMetricPolicy metrics;
    private final AnalyticsMapper analytics;
    public SqlValidationService(SqlPolicy policy,PublishedMetricPolicy metrics,AnalyticsMapper analytics) { this.policy=policy;this.metrics=metrics;this.analytics=analytics; }
    public ValidatedSql validate(SqlAgentTask task,SqlAgentResult result) {
        return validateAll(task, result).current();
    }

    /** 两期都完成安全与业务检查才提交校验结果，任何硬拒绝优先于可修复偏差。 */
    public ValidatedSqlPair validateAll(SqlAgentTask task, SqlAgentResult result) {
        SqlProtocolRules.validateTask(task);
        SqlProtocolRules.validateResult(result);
        if (result.getStatus()!=SqlGenerationStatus.READY) { throw new IllegalArgumentException("SQL未就绪。"); }
        SqlCandidate candidate=result.getCandidate();
        boolean compare = task.getConditions().getCompare();
        if (compare != (candidate.getComparison() != null)) {
            throw new IllegalArgumentException("同期候选与任务不匹配。");
        }
        List<AnalyticsRule> rules = analytics.rules(task.getReleaseVersion());
        SqlPolicy.Inspection current = inspect(task, candidate, rules);
        SqlPolicy.Inspection previous = null;
        if (compare) {
            SqlAgentTask other = comparisonTask(task, candidate.getComparison());
            previous = inspect(other, candidate.getComparison(), rules);
        }
        if (current.defect() != null) {
            throw new SqlValidationException(current.defect(), SqlValidationFeedback.Target.CURRENT);
        }
        if (previous != null && previous.defect() != null) {
            throw new SqlValidationException(previous.defect(), SqlValidationFeedback.Target.COMPARISON);
        }
        return new ValidatedSqlPair(current.validated(), previous == null ? null : previous.validated());
    }

    private SqlPolicy.Inspection inspect(SqlAgentTask task, SqlCandidate candidate, List<AnalyticsRule> rules) {
        if (candidate.getMetricChecks() == null || candidate.getColumns() == null) {
            throw new IllegalArgumentException("候选结构不完整。");
        }
        SqlPolicy.Inspection validated = policy.inspect(candidate.getSql(), task.getCatalog(),
                SqlParameters.bind(candidate.getParameters()));
        if (candidate.getCalculation()!=null && candidate.getCalculation().length()>2000) { throw new IllegalArgumentException("口径过长。"); }
        Set<String> expected=new LinkedHashSet<>();AgentConditions conditions=task.getConditions();
        if (conditions.getMetric()!=null) { expected.add(conditions.getMetric()); }
        for(AnalyticsRule rule:rules) {
            for(String output:validated.outputs()) { if(output.equalsIgnoreCase(rule.getMetricId())) { expected.add(rule.getMetricId()); } }
        }
        Set<String> declared=new LinkedHashSet<>();
        for(SqlMetricCheck check:candidate.getMetricChecks()) {
            if(check==null || check.getMetric()==null || check.getStart()==null || check.getEnd()==null || check.getEnd().isAfter(task.getAsOf())) { throw new IllegalArgumentException("指标声明不完整。"); }
            if (conditions.getMetric()!=null && (!Objects.equals(check.getStart(),conditions.getRangeStart()) || !Objects.equals(check.getEnd(),conditions.getRangeEnd())
                || !Objects.equals(check.getSkuId(),conditions.getSkuId()) || !Objects.equals(check.getCategoryId(),conditions.getCategoryId())
                || !Objects.equals(check.getGroupBy(),conditions.getGroupBy()==null ? "TOTAL" : conditions.getGroupBy()))) { throw new IllegalArgumentException("指标声明与任务条件不一致。"); }
            declared.add(check.getMetric());
        }
        if (!declared.containsAll(expected) || (!expected.isEmpty() && !expected.containsAll(declared))) { throw new IllegalArgumentException("指标声明与任务不一致。"); }
        SqlFilterPolicy.prove(task, candidate);
        if (!declared.isEmpty()) {
            SqlDefect defect = metrics.inspect(candidate, rules);
            if (defect != null) {
                if (declared.size() != 1) {
                    throw new IllegalArgumentException("无法唯一确定待修正的指标。");
                }
                if (defect == SqlDefect.METRIC_TIME_FIELD) {
                    String timeField = null;
                    for (AnalyticsRule rule : rules) {
                        if (declared.contains(rule.getMetricId())) {
                            timeField = rule.getTimeField();
                        }
                    }
                    boolean created = "ORDER_CREATED_AT".equals(timeField);
                    String table = created ? "q_orders" : "q_order_events";
                    String column = created ? "created_at" : "occurred_at";
                    if (!task.getCatalog().tables().getOrDefault(table, Set.of()).contains(column)) {
                        throw new IllegalArgumentException("目标时间列未获授权。");
                    }
                }
                return new SqlPolicy.Inspection(validated.outputs(), null, defect);
            }
        }
        return validated;
    }

    private SqlAgentTask comparisonTask(SqlAgentTask task, SqlCandidate comparison) {
        AgentConditions conditions=task.getConditions();
        if(!conditions.getCompare() || conditions.getMetric()==null || conditions.getRangeStart()==null || conditions.getRangeEnd()==null
            || comparison==null || comparison.getComparison()!=null) {throw new IllegalArgumentException("缺少可证明的同期比较候选。");}
        AgentConditions previous=com.commerce.dataagent.domain.rule.agent.AgentRoutingRules.copy(conditions);previous.setCompare(false);
        previous.setRangeStart(conditions.getRangeStart().minus(7,java.time.temporal.ChronoUnit.DAYS));previous.setRangeEnd(conditions.getRangeEnd().minus(7,java.time.temporal.ChronoUnit.DAYS));
        SqlAgentTask other=new SqlAgentTask();other.setProtocolVersion(1);other.setRunId(task.getRunId());other.setQuestion(task.getQuestion());other.setGoal(task.getGoal());other.setConditions(previous);
        other.setFilters(task.getFilters());other.setReleaseVersion(task.getReleaseVersion());other.setSchemaVersion(task.getSchemaVersion());other.setCatalog(task.getCatalog());other.setAsOf(task.getAsOf());other.setRemainingMillis(task.getRemainingMillis());
        return other;
    }
}
