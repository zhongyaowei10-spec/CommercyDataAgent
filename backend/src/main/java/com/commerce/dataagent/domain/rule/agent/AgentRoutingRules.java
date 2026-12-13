package com.commerce.dataagent.domain.rule.agent;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.AnalyticsRange;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import com.commerce.dataagent.exception.AnalyticsFailure;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 模型只提供候选；本规则决定允许覆盖的条件和可执行路由。 */
@Component
public class AgentRoutingRules {
    private static final Set<String> OVERRIDES = Set.of("metric", "time", "sku", "category", "compare", "group");
    private final AnalyticsTimeRanges ranges;

    public AgentRoutingRules(AnalyticsTimeRanges ranges) {
        this.ranges = ranges;
    }

    /** 路由规则：合并候选与上下文，检查已发布指标和缺失条件，再决定查询、澄清、解释、缺数据或重试。 */
    public void validate(AgentRunState run, Set<String> metrics) {
        if (run.getFailureCode() != null) {
            decide(run, RouteDecision.RETRYABLE_FAILURE, "解析服务暂不可用，请重试。");
            return;
        }
        AgentIntentCandidate candidate = run.getCandidate();
        if (candidate == null || candidate.getOverrides() == null
                || !OVERRIDES.containsAll(candidate.getOverrides())
                || !Set.of("QUERY", "COMPARE", "EXPLAIN", "CLARIFY").contains(String.valueOf(candidate.getIntent()))) {
            decide(run, RouteDecision.CLARIFY, "请说明要查询的指标、日期和筛选条件。");
            return;
        }
        AgentConditions conditions;
        Set<String> pending = new LinkedHashSet<>(run.getPendingFields());
        try {
            boolean frozenRetry = run.getRetryOf() != null && run.getResolved() != null;
            if (frozenRetry) {
                conditions = copy(run.getResolved());
            } else {
                AgentConditions base = run.getDraft() == null ? run.getConfirmed() : run.getDraft();
                conditions = merge(base, candidate);
            }
            pending.removeAll(candidate.getOverrides());
            if ("CLARIFY".equals(candidate.getIntent())) {
                conditions.setMetric(null);
                pending.add("metric");
            }
            run.setResolved(conditions);
            validateConditions(conditions);
        } catch (AnalyticsFailure | IllegalArgumentException failure) {
            if (candidate.getOverrides().contains("time")) {
                pending.add("time");
            }
            run.setPendingFields(new ArrayList<>(pending));
            decide(run, RouteDecision.CLARIFY, "日期、筛选或分组无效，请重新说明。");
            return;
        }
        if ("conversionRate".equals(conditions.getMetric())) {
            decide(run, RouteDecision.MISSING_DATA, "缺少访问和会话数据，无法计算转化率。");
            return;
        }
        if (conditions.getMetric() != null && !metrics.contains(conditions.getMetric())) {
            run.setPendingFields(List.of("metric"));
            decide(run, RouteDecision.CLARIFY, "该指标未在本版规则中定义，请选择已发布指标。");
            return;
        }
        if (run.getRetrievalFailed()
                && (run.getExactMetric() == null || !run.getExactMetric().equals(conditions.getMetric()))) {
            decide(run, RouteDecision.RETRYABLE_FAILURE, "知识检索暂不可用，无法确认该问法，请重试。");
            return;
        }
        if ("EXPLAIN".equals(candidate.getIntent())) {
            if (conditions.getMetric() == null) {
                decide(run, RouteDecision.CLARIFY, "请指定需要解释的指标。");
            } else {
                run.setPendingFields(List.of());
                decide(run, RouteDecision.EXPLAIN, null);
            }
            return;
        }
        Set<String> missing = new LinkedHashSet<>(pending);
        if (conditions.getMetric() == null || "CLARIFY".equals(candidate.getIntent())) {
            missing.add("metric");
        }
        if (conditions.getRangeStart() == null || conditions.getRangeEnd() == null) {
            missing.add("time");
        }
        run.setPendingFields(new ArrayList<>(missing));
        if (!missing.isEmpty()) {
            decide(run, RouteDecision.CLARIFY, "请补充" + String.join("、", missing) + "；销售额请确认按实付、退款还是其他口径。");
            return;
        }
        decide(run, RouteDecision.QUERY, null);
    }

    /** 上下文合并规则：只覆盖候选明确声明的条件键，未声明的条件沿用基础上下文，避免追问误清空条件。 */
    public AgentConditions merge(AgentConditions base, AgentIntentCandidate candidate) {
        AgentConditions result = copy(base);
        for (String field : candidate.getOverrides()) {
            switch (field) {
                case "metric":
                    result.setMetric(candidate.getMetric());
                    break;
                case "category":
                    result.setCategoryId(candidate.getCategoryId());
                    break;
                case "sku":
                    result.setSkuId(candidate.getSkuId());
                    break;
                case "group":
                    result.setGroupBy(candidate.getGroupBy());
                    break;
                case "compare":
                    result.setCompare(Boolean.TRUE.equals(candidate.getCompare()));
                    break;
                case "time":
                    AnalyticsQuery query = new AnalyticsQuery();
                    query.setPeriod(candidate.getPeriod());
                    query.setRangeStart(candidate.getRangeStart());
                    query.setRangeEnd(candidate.getRangeEnd());
                    query.setStartDate(candidate.getStartDate());
                    query.setEndDate(candidate.getEndDate());
                    AnalyticsRange range = ranges.resolve(query);
                    result.setRangeStart(range.getStart());
                    result.setRangeEnd(range.getEnd());
                    break;
                default:
                    throw new IllegalArgumentException("未知条件");
            }
        }
        if ("COMPARE".equals(candidate.getIntent())) {
            result.setCompare(true);
        }
        return result;
    }

    /** 条件规则：核对筛选标识、分组和时间范围，不访问经营数据或保存上下文。 */
    public void validateConditions(AgentConditions conditions) {
        if ((conditions.getSkuId() != null && conditions.getSkuId() <= 0)
                || (conditions.getCategoryId() != null && conditions.getCategoryId() <= 0)
                || (conditions.getGroupBy() != null && !Set.of("DAY", "CATEGORY", "SKU").contains(conditions.getGroupBy()))) {
            throw new IllegalArgumentException("非法筛选");
        }
        if (conditions.getRangeStart() != null || conditions.getRangeEnd() != null) {
            ranges.resolve(query(conditions));
        }
    }

    /** 上下文复制：创建独立的指标条件对象，避免本轮修改直接污染已确认或待澄清条件。 */
    public static AgentConditions copy(AgentConditions source) {
        AgentConditions target = new AgentConditions();
        if (source == null) {
            return target;
        }
        target.setMetric(source.getMetric());
        target.setFilters(source.getFilters()==null ? new ArrayList<>() : new ArrayList<>(source.getFilters()));
        target.setRangeStart(source.getRangeStart());
        target.setRangeEnd(source.getRangeEnd());
        target.setSkuId(source.getSkuId());
        target.setCategoryId(source.getCategoryId());
        target.setCompare(source.getCompare());
        target.setGroupBy(source.getGroupBy());
        return target;
    }

    /** 查询适配：将已解析的会话条件转换为共享经营查询请求，不在此执行查询。 */
    public static AnalyticsQuery query(AgentConditions conditions) {
        AnalyticsQuery query = new AnalyticsQuery();
        query.setMetric(conditions.getMetric());
        query.setRangeStart(conditions.getRangeStart());
        query.setRangeEnd(conditions.getRangeEnd());
        query.setSkuId(conditions.getSkuId());
        query.setCategoryId(conditions.getCategoryId());
        query.setCompare(conditions.getCompare());
        return query;
    }

    /** 路由状态写入：统一设置当前轮次的处理路线及提示，供 Graph 的条件边选择后续节点。 */
    private void decide(AgentRunState run, RouteDecision route, String message) {
        run.setRoute(route);
        run.setMessage(message);
    }
}
