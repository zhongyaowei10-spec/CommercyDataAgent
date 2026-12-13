package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;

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
    private final SqlKnowledgeService evidence;
    private final com.commerce.dataagent.integration.chat.ChatAgentModel chat;
    private final java.time.Clock clock;
    public ComposeAnswerService(AnalyticsMapper analytics,KnowledgeMapper knowledge,SqlKnowledgeService evidence,
            com.commerce.dataagent.integration.chat.ChatAgentModel chat,java.time.Clock clock){
        this.analytics=analytics;this.knowledge=knowledge;this.evidence=evidence;this.chat=chat;this.clock=clock;
    }
    public void apply(AgentRunState run) {
        if(run.getRoute()==RouteDecision.CHAT){
            try {
                run.getChatContext().setRemainingMillis(45000-com.commerce.dataagent.domain.rule.agent.AgentRunTiming.elapsedMillis(run,clock));
                run.setMessage(chat.reply(run.getQuestion(),run.getChatContext()));
            } catch(RuntimeException failure){run.setRoute(RouteDecision.RETRYABLE_FAILURE);run.setFailureCode("CHAT_REPLY_UNAVAILABLE");run.setMessage("聊天回复暂不可用，请重试。");}
            return;
        }
        if(run.getRoute()==RouteDecision.SQL_GENERATED){run.setMessage("SQL已生成并校验，未执行查询。");return;}
        if(run.getRoute()==RouteDecision.QUERY && run.getSqlResult()!=null){
            run.setMessage("查询成功，返回"+run.getSqlResult().rows().size()+"行"+(run.getSqlResult().truncated() ? "；结果已截断。" : "。"));return;
        }
        if (run.getRoute() != RouteDecision.EXPLAIN) {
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
