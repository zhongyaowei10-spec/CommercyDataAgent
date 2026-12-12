package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import com.commerce.dataagent.domain.dto.agent.RouteDecision;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.exception.AnalyticsFailure;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** 复用共享经营查询，候选仅经管理员试算入口执行。 */
@Service
public class ExecuteQueryService {
    private final AnalyticsService analytics;
    private final AnalyticsMapper mapper;
    private final com.commerce.dataagent.service.sql.SqlAgentService sql;
    public ExecuteQueryService(AnalyticsService analytics, AnalyticsMapper mapper) { this(analytics, mapper,null); }
    @org.springframework.beans.factory.annotation.Autowired
    public ExecuteQueryService(AnalyticsService analytics, AnalyticsMapper mapper, com.commerce.dataagent.service.sql.SqlAgentService sql) {
        this.analytics = analytics; this.mapper = mapper; this.sql=sql;
    }
    /** 图节点 executeQuery：在 Graph 已选择查询分支后，按固定版本执行指标查询或受控 SQL，并将结果写入本轮状态。 */
    public void apply(AgentRunState run) {
        if (run.getSqlMode()) { sql.execute(run); return; }
        try {
            if (run.getTrial()) {
                run.setDashboard(analytics.previewRules(AgentRoutingRules.query(run.getResolved()),
                        mapper.rules(run.getReleaseVersion()), run.getReleaseVersion()));
            } else {
                run.setDashboard(analytics.queryAtVersion(AgentRoutingRules.query(run.getResolved()), run.getReleaseVersion()));
            }
        } catch (AccessDeniedException failure) {
            throw failure;
        } catch (AnalyticsFailure failure) {
            run.setRoute(RouteDecision.CLARIFY);
            run.setMessage("查询条件与本版规则不匹配，请调整条件。");
        } catch (RuntimeException failure) {
            run.setRoute(RouteDecision.RETRYABLE_FAILURE);
            run.setFailureCode("QUERY_UNAVAILABLE");
            run.setMessage("经营查询暂不可用，请按原条件重试。");
        }
    }
}
