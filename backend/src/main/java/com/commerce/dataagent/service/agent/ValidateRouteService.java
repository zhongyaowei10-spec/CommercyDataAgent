package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import com.commerce.dataagent.domain.dto.agent.RouteDecision;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.AgentFilterMapper;
import com.commerce.dataagent.domain.dto.agent.AgentIntentCandidate;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.stereotype.Service;

/** 根据同版规则、授权目录与待补条件决定是否允许经营查询。 */
@Service
public class ValidateRouteService {
    private final AgentRoutingRules rules;
    private final AnalyticsMapper mapper;
    private final AgentFilterMapper filters;
    private final com.commerce.dataagent.service.sql.SqlAgentService sql;
    public ValidateRouteService(AgentRoutingRules rules, AnalyticsMapper mapper, AgentFilterMapper filters) { this(rules, mapper, filters,null); }
    @org.springframework.beans.factory.annotation.Autowired
    public ValidateRouteService(AgentRoutingRules rules, AnalyticsMapper mapper, AgentFilterMapper filters, com.commerce.dataagent.service.sql.SqlAgentService sql) {
        this.rules = rules; this.mapper = mapper; this.filters = filters; this.sql=sql;
    }
    /** 图节点 validateRoute：校验候选、解析筛选并确定查询、澄清、解释或失败路线；此处不执行经营查询。 */
    public void apply(AgentRunState run) {
        if (run.getSqlMode()) { sql.validate(run); return; }
        try {
            if (!resolveFilters(run.getCandidate())) {
                run.setRoute(RouteDecision.CLARIFY);
                run.setMessage("商品或品类未找到唯一匹配，请重新说明。");
                return;
            }
            Set<String> metrics = new LinkedHashSet<>();
            for (AnalyticsRule rule : mapper.rules(run.getReleaseVersion())) {
                metrics.add(rule.getMetricId());
            }
            rules.validate(run, metrics);
        } catch (RuntimeException failure) {
            run.setRoute(RouteDecision.RETRYABLE_FAILURE);
            run.setMessage("规则校验暂不可用，请重试。");
            run.setFailureCode("RULES_UNAVAILABLE");
        }
    }

    /** 筛选解析：将模型给出的商品或分类名称解析为唯一业务标识，歧义和不存在的对象交由用户澄清。 */
    private boolean resolveFilters(AgentIntentCandidate candidate) {
        if (candidate == null || candidate.getOverrides() == null) {
            return true;
        }
        if (candidate.getOverrides().contains("category")) {
            if (candidate.getCategoryName() != null) {
                List<Long> found = filters.categories(candidate.getCategoryName());
                if (found.size() != 1) { return false; }
                candidate.setCategoryId(found.getFirst());
            }
            if (candidate.getCategoryId() != null && !filters.categoryExists(candidate.getCategoryId())) { return false; }
        }
        if (candidate.getOverrides().contains("sku")) {
            if (candidate.getSkuName() != null) {
                List<Long> found = filters.skus(candidate.getSkuName());
                if (found.size() != 1) { return false; }
                candidate.setSkuId(found.getFirst());
            }
            if (candidate.getSkuId() != null && !filters.skuExists(candidate.getSkuId())) { return false; }
        }
        return true;
    }
}
