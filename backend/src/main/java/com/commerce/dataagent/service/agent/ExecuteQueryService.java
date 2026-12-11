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
    public ExecuteQueryService(AnalyticsService analytics, AnalyticsMapper mapper) {
        this.analytics = analytics; this.mapper = mapper;
    }
    public void apply(AgentRunState run) {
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
