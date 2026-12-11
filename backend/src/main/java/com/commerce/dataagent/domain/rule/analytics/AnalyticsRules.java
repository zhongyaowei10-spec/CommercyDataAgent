package com.commerce.dataagent.domain.rule.analytics;

import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.exception.AnalyticsFailure;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 校验指标字段、聚合方式与依赖关系，限制可执行的经营规则。 */
@Component
public class AnalyticsRules {
    private static final Set<String> TIMES = Set.of("EVENT_OCCURRED_AT", "ORDER_CREATED_AT");
    private static final Set<String> VALUES = Set.of("LINE_AMOUNT", "QUANTITY", "ORDER_ID");
    private static final Set<String> AGGREGATIONS = Set.of("SUM", "COUNT", "COUNT_DISTINCT");
    private static final Set<String> OPERATIONS = Set.of("ADD", "SUBTRACT", "RATIO");

    public Map<String, AnalyticsRule> validate(List<AnalyticsRule> rules) {
        if (rules.isEmpty() || rules.size() > 32) {
            throw AnalyticsFailure.unavailable("经营规则缺失或超出上限，请管理员检查当前发布版本。");
        }
        Map<String, AnalyticsRule> indexed = new LinkedHashMap<>();
        for (AnalyticsRule rule : rules) {
            if (rule.getMetricId() == null || indexed.containsKey(rule.getMetricId())) {
                throw AnalyticsFailure.unavailable("指标标识缺失或重复。");
            }
            indexed.put(rule.getMetricId(), rule);
            validateFields(rule);
        }
        for (String id : indexed.keySet()) {
            checkDependencies(id, indexed, new HashSet<>());
        }
        for (String id : List.of("paidAmount", "paidOrders", "quantity", "refundAmount")) {
            if (!indexed.containsKey(id)) {
                throw AnalyticsFailure.unavailable("当前版本缺少基础指标 " + id);
            }
        }
        return indexed;
    }

    private void validateFields(AnalyticsRule rule) {
        if (!"ORDER_ITEMS".equals(rule.getDataset()) || rule.getDimensions() == null) {
            throw AnalyticsFailure.unavailable("指标 " + rule.getMetricId() + " 的数据集或维度未获准。");
        }
        Set<String> dimensions = new HashSet<>(Arrays.asList(rule.getDimensions().split(",")));
        if (dimensions.isEmpty() || !Set.of("DAY", "SKU", "CATEGORY").containsAll(dimensions)) {
            throw AnalyticsFailure.unavailable("指标 " + rule.getMetricId() + " 的统计粒度不兼容。");
        }
        if (rule.getOperation() != null) {
            if (rule.getSkuFilter() != null || rule.getCategoryFilter() != null) {
                throw AnalyticsFailure.unavailable("组合指标 " + rule.getMetricId() + " 的固定过滤须配置在基础依赖指标。");
            }
            if (!OPERATIONS.contains(rule.getOperation())) {
                throw AnalyticsFailure.unavailable("组合指标操作未获准。");
            }
            return;
        }
        boolean validEvent = "PAYMENT".equals(rule.getEventType()) || "REFUND".equals(rule.getEventType());
        boolean validTime = rule.getTimeField() != null && TIMES.contains(rule.getTimeField());
        boolean validValue = rule.getValueField() != null && VALUES.contains(rule.getValueField());
        boolean validAggregation = rule.getAggregation() != null && AGGREGATIONS.contains(rule.getAggregation());
        boolean invalidSum = "SUM".equals(rule.getAggregation()) && "ORDER_ID".equals(rule.getValueField());
        if (!validEvent || !validTime || !validValue || !validAggregation || invalidSum) {
            throw AnalyticsFailure.unavailable("指标 " + rule.getMetricId() + " 的字段 " + rule.getValueField()
                    + "、时间字段 " + rule.getTimeField() + " 或聚合 " + rule.getAggregation() + " 未获准。");
        }
    }

    private void checkDependencies(String id, Map<String, AnalyticsRule> rules, Set<String> path) {
        AnalyticsRule rule = rules.get(id);
        if (rule == null || path.contains(id)) {
            throw AnalyticsFailure.unavailable("指标 " + id + " 存在缺失依赖或循环依赖。");
        }
        if (rule.getOperation() == null) {
            return;
        }
        path.add(id);
        checkDependencies(rule.getLeftMetric(), rules, path);
        checkDependencies(rule.getRightMetric(), rules, path);
        Set<String> dimensions = Set.copyOf(Arrays.asList(rule.getDimensions().split(",")));
        AnalyticsRule left = rules.get(rule.getLeftMetric());
        AnalyticsRule right = rules.get(rule.getRightMetric());
        if (!Arrays.asList(left.getDimensions().split(",")).containsAll(dimensions)
                || !Arrays.asList(right.getDimensions().split(",")).containsAll(dimensions)) {
            throw AnalyticsFailure.unavailable("指标 " + id + " 的依赖维度不兼容。");
        }
        path.remove(id);
    }
}
