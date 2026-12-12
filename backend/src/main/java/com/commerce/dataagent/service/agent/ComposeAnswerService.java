package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.dto.agent.RouteDecision;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;

/** 答案、图表和明细条件均使用查询快照，解释使用同版规则取证。 */
@Service
public class ComposeAnswerService {
    private final AnalyticsMapper analytics;
    private final KnowledgeMapper knowledge;
    private final AgentKnowledgeService evidence;
    private final com.commerce.dataagent.service.sql.SqlAgentService sql;
    public ComposeAnswerService(AnalyticsMapper analytics, KnowledgeMapper knowledge, AgentKnowledgeService evidence) { this(analytics, knowledge, evidence,null); }
    @org.springframework.beans.factory.annotation.Autowired
    public ComposeAnswerService(AnalyticsMapper analytics, KnowledgeMapper knowledge, AgentKnowledgeService evidence, com.commerce.dataagent.service.sql.SqlAgentService sql) {
        this.analytics = analytics; this.knowledge = knowledge; this.evidence = evidence; this.sql=sql;
    }
    /** 图节点 composeAnswer：依据本轮查询快照或同版口径证据组织答案，不重新执行经营查询。 */
    public void apply(AgentRunState run) {
        if (run.getSqlMode()) { sql.compose(run); return; }
        if (run.getRoute() == RouteDecision.QUERY) {
            BigDecimal value = run.getDashboard().getMetrics().get(run.getResolved().getMetric());
            run.setMessage(value == null ? "分母为零或依赖指标无法计算。" : "查询成功：" + value.toPlainString());
        }
        if (run.getRoute() != RouteDecision.EXPLAIN && run.getRoute() != RouteDecision.QUERY) {
            return;
        }
        try {
            for (AnalyticsRule rule : analytics.rules(run.getReleaseVersion())) {
                if (!rule.getMetricId().equals(run.getResolved().getMetric())) {
                    continue;
                }
                if (run.getRoute() == RouteDecision.EXPLAIN) {
                    run.setMessage(rule.getLabel() + "：事件 " + rule.getEventType() + "，统计日期字段 " + rule.getTimeField()
                            + "，数值字段 " + rule.getValueField() + "，聚合 " + rule.getAggregation()
                            + (rule.getOperation() == null ? "" : "，组合 " + rule.getLeftMetric() + " " + rule.getOperation() + " " + rule.getRightMetric())
                            + "；区间按北京时间解释，结束时刻不含。");
                }
                for (KnowledgeEntry entry : knowledge.releaseEntries(run.getReleaseVersion())) {
                    boolean metric = "METRIC_DEFINITION".equals(entry.getKnowledgeType()) && rule.getMetricId().equals(entry.getTargetId());
                    boolean field = "FIELD_DEFINITION".equals(entry.getKnowledgeType())
                            && (entry.getTargetId().equals(rule.getTimeField()) || entry.getTargetId().equals(rule.getValueField()));
                    if (metric || field) {
                        run.getEvidence().add(evidence.evidence(entry, run.getReleaseVersion(), "RELEASE_SNAPSHOT"));
                    }
                }
            }
        } catch (RuntimeException failure) {
            if (run.getRoute() == RouteDecision.EXPLAIN) {
                run.setRoute(RouteDecision.RETRYABLE_FAILURE);
                run.setMessage("口径证据暂不可用，请重试。");
            }
        }
    }
}
