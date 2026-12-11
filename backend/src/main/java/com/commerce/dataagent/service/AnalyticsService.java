package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.AnalyticsRange;
import com.commerce.dataagent.domain.po.AnalyticsBucketPO;
import com.commerce.dataagent.domain.po.AnalyticsDetailPO;
import com.commerce.dataagent.domain.po.AnalyticsFieldPO;
import com.commerce.dataagent.domain.po.AnalyticsRulePO;
import com.commerce.dataagent.domain.vo.AnalyticsBucketVO;
import com.commerce.dataagent.domain.vo.AnalyticsComparisonVO;
import com.commerce.dataagent.domain.vo.AnalyticsDashboardVO;
import com.commerce.dataagent.domain.vo.AnalyticsDetailsVO;
import com.commerce.dataagent.domain.vo.AnalyticsDetailVO;
import com.commerce.dataagent.domain.vo.AnalyticsFieldVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnalyticsService {
    private final AnalyticsMapper mapper;
    private final AnalyticsTimeRanges timeRanges;
    private final AnalyticsRules ruleValidator;
    private final Clock clock;

    public AnalyticsService(AnalyticsMapper mapper, AnalyticsTimeRanges timeRanges,
                            AnalyticsRules ruleValidator, Clock clock) {
        this.mapper = mapper;
        this.timeRanges = timeRanges;
        this.ruleValidator = ruleValidator;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AnalyticsDashboardVO query(AnalyticsQuery query) {
        authorize();
        validateFilters(query);
        AnalyticsRange range = timeRanges.resolve(query);
        String version = activeVersion();
        return dashboard(query, range, version);
    }

    @Transactional(readOnly = true)
    public AnalyticsDashboardVO queryAtVersion(AnalyticsQuery query, String version) {
        authorize();
        validateFilters(query);
        validateVersion(version);
        return dashboard(query, timeRanges.resolve(query), version);
    }

    @Transactional(readOnly = true)
    public AnalyticsDashboardVO previewRules(AnalyticsQuery query, List<AnalyticsRulePO> rules, String draftLabel) {
        KnowledgePermissions.requireAdmin();
        validateFilters(query);
        Map<String, AnalyticsRulePO> validated = ruleValidator.validate(rules);
        return dashboard(query, timeRanges.resolve(query), draftLabel, validated);
    }

    private AnalyticsDashboardVO dashboard(AnalyticsQuery query, AnalyticsRange range, String version) {
        Map<String, AnalyticsRulePO> rules = ruleValidator.validate(mapper.rules(version));
        return dashboard(query, range, version, rules);
    }

    private AnalyticsDashboardVO dashboard(AnalyticsQuery query, AnalyticsRange range, String version,
                                           Map<String, AnalyticsRulePO> rules) {
        Map<String, BigDecimal> totals = totals(query, range, rules);

        AnalyticsDashboardVO result = new AnalyticsDashboardVO();
        result.setRuleVersion(version);
        result.setRange(range);
        result.setMetrics(totals);
        Map<String, String> messages = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal> entry : totals.entrySet()) {
            if (entry.getValue() == null) {
                messages.put(entry.getKey(), "分母为零或依赖指标无法计算。");
            }
        }
        result.setMetricMessages(messages);
        result.setTrend(evaluate("paidAmount", "DAY", query, range, rules, new LinkedHashMap<>()));
        result.setCategoryRanking(evaluate("paidAmount", "CATEGORY", query, range, rules, new LinkedHashMap<>()));
        result.setProductRanking(evaluate("paidAmount", "SKU", query, range, rules, new LinkedHashMap<>()));
        result.setQueriedAt(clock.instant());
        result.setDataUpdatedAt(mapper.updatedAt());
        result.setPendingShipment(mapper.pending("PENDING_SHIPMENT"));
        result.setPendingRefund(mapper.pending("REFUND_REQUESTED"));
        if (query.getCompare()) {
            result.setComparison(compare(query, range.previousWeek(), rules, totals, version));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public AnalyticsDetailsVO details(AnalyticsQuery query) {
        authorize();
        validateFilters(query);
        AnalyticsRange range = timeRanges.resolve(query);
        String version = activeVersion();
        if (query.getRuleVersion() != null) {
            validateVersion(query.getRuleVersion());
            version = query.getRuleVersion();
        }
        Map<String, AnalyticsRulePO> rules = ruleValidator.validate(mapper.rules(version));
        AnalyticsRulePO rule = rules.get(query.getMetric());
        if (rule == null || rule.getOperation() != null) {
            throw AnalyticsFailure.invalid("请选择已定义的基础指标查看交易明细。");
        }
        validateRuleFilters(rule, query);
        List<AnalyticsDetailPO> rows = mapper.details(rule, range, query, query.getLimit() + 1);
        List<AnalyticsDetailVO> items = new ArrayList<>();
        int count = Math.min(query.getLimit(), rows.size());
        for (int index = 0; index < count; index++) {
            items.add(toDetail(rows.get(index)));
        }
        AnalyticsDetailsVO result = new AnalyticsDetailsVO();
        result.setRuleVersion(version);
        result.setRange(range);
        result.setItems(items);
        result.setLimit(query.getLimit());
        result.setOffset(query.getOffset());
        result.setHasMore(rows.size() > query.getLimit());
        return result;
    }

    public List<AnalyticsFieldVO> fields() {
        authorize();
        List<AnalyticsFieldVO> result = new ArrayList<>();
        for (AnalyticsFieldPO field : mapper.fields()) {
            AnalyticsFieldVO item = new AnalyticsFieldVO();
            item.setId(field.getId());
            item.setLabel(field.getLabel());
            item.setDataType(field.getDataType());
            item.setUnit(field.getUnit());
            item.setDescription(field.getDescription());
            result.add(item);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, List<AnalyticsBucketVO>> options() {
        authorize();
        return Map.of("products", toBuckets(mapper.products()), "categories", toBuckets(mapper.categories()));
    }

    private String activeVersion() {
        String version = mapper.activeVersion();
        if (version == null) {
            throw AnalyticsFailure.unavailable("当前没有生效的经营规则版本。");
        }
        return version;
    }

    private void validateVersion(String version) {
        if (version == null || version.length() > 40 || !mapper.releaseExists(version)) {
            throw AnalyticsFailure.invalid("经营规则版本不存在，请刷新查询。");
        }
        if (!mapper.releaseReadable(version)) {
            throw new AccessDeniedException("候选规则尚未激活，只能在管理员草稿试算中使用。");
        }
    }

    private Map<String, BigDecimal> totals(AnalyticsQuery query, AnalyticsRange range,
                                          Map<String, AnalyticsRulePO> rules) {
        Map<String, List<AnalyticsBucketVO>> cache = new LinkedHashMap<>();
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        for (String id : rules.keySet()) {
            List<AnalyticsBucketVO> values = evaluate(id, "TOTAL", query, range, rules, cache);
            BigDecimal value = BigDecimal.ZERO;
            if (!values.isEmpty()) {
                value = values.getFirst().getValue();
            }
            totals.put(id, value);
        }
        return totals;
    }

    private List<AnalyticsBucketVO> evaluate(String id, String group, AnalyticsQuery query, AnalyticsRange range,
                                            Map<String, AnalyticsRulePO> rules,
                                            Map<String, List<AnalyticsBucketVO>> cache) {
        if (cache.containsKey(id)) {
            return cache.get(id);
        }
        AnalyticsRulePO rule = rules.get(id);
        validateRuleFilters(rule, query);
        if (!"TOTAL".equals(group) && !java.util.Arrays.asList(rule.getDimensions().split(",")).contains(group)) {
            return new ArrayList<>();
        }
        List<AnalyticsBucketVO> result;
        if (rule.getOperation() == null) {
            List<AnalyticsBucketPO> rows = mapper.aggregate(rule, range, query, group);
            if (rows.size() > 1000) {
                throw AnalyticsFailure.invalid("分组数量超出 1000，请缩小日期或商品范围。");
            }
            result = toBuckets(rows);
        } else {
            List<AnalyticsBucketVO> left = evaluate(rule.getLeftMetric(), group, query, range, rules, cache);
            List<AnalyticsBucketVO> right = evaluate(rule.getRightMetric(), group, query, range, rules, cache);
            result = combine(rule.getOperation(), left, right);
        }
        if ("DAY".equals(group)) {
            result.sort(Comparator.comparing(AnalyticsBucketVO::getKey));
        } else {
            result.sort(Comparator.comparing(AnalyticsBucketVO::getValue,
                    Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(AnalyticsBucketVO::getKey));
        }
        cache.put(id, result);
        return result;
    }

    private List<AnalyticsBucketVO> combine(String operation, List<AnalyticsBucketVO> left,
                                            List<AnalyticsBucketVO> right) {
        Map<String, AnalyticsBucketVO> labels = new LinkedHashMap<>();
        Map<String, BigDecimal> leftValues = new LinkedHashMap<>();
        Map<String, BigDecimal> rightValues = new LinkedHashMap<>();
        for (AnalyticsBucketVO value : left) {
            labels.put(value.getKey(), value);
            leftValues.put(value.getKey(), value.getValue());
        }
        for (AnalyticsBucketVO value : right) {
            labels.putIfAbsent(value.getKey(), value);
            rightValues.put(value.getKey(), value.getValue());
        }
        List<AnalyticsBucketVO> result = new ArrayList<>();
        for (AnalyticsBucketVO label : labels.values()) {
            BigDecimal first = leftValues.getOrDefault(label.getKey(), BigDecimal.ZERO);
            BigDecimal second = rightValues.getOrDefault(label.getKey(), BigDecimal.ZERO);
            result.add(bucket(label.getKey(), label.getLabel(), MetricCalculator.calculate(operation, first, second)));
        }
        return result;
    }

    private AnalyticsComparisonVO compare(AnalyticsQuery query, AnalyticsRange range,
                                          Map<String, AnalyticsRulePO> rules, Map<String, BigDecimal> current,
                                          String version) {
        Map<String, BigDecimal> previous = totals(query, range, rules);
        AnalyticsComparisonVO comparison = new AnalyticsComparisonVO();
        comparison.setRange(range);
        comparison.setRuleVersion(version);
        comparison.setPreviousMetrics(previous);
        BigDecimal currentPaid = current.get("paidAmount");
        BigDecimal previousPaid = previous.get("paidAmount");
        if (currentPaid != null && previousPaid != null) {
            comparison.setPaidDifference(currentPaid.subtract(previousPaid));
            comparison.setPaidChangePercent(MetricCalculator.changePercent(currentPaid, previousPaid));
        }
        if (comparison.getPaidChangePercent() == null) {
            comparison.setPercentageMessage("基期为零或指标无法计算，变化百分比无法计算。");
        }
        return comparison;
    }

    private List<AnalyticsBucketVO> toBuckets(List<AnalyticsBucketPO> rows) {
        List<AnalyticsBucketVO> result = new ArrayList<>();
        for (AnalyticsBucketPO row : rows) {
            result.add(bucket(row.getKey(), row.getLabel(), row.getValue()));
        }
        return result;
    }

    private AnalyticsBucketVO bucket(String key, String label, BigDecimal value) {
        AnalyticsBucketVO result = new AnalyticsBucketVO();
        result.setKey(key);
        result.setLabel(label);
        result.setValue(value);
        return result;
    }

    private AnalyticsDetailVO toDetail(AnalyticsDetailPO row) {
        AnalyticsDetailVO result = new AnalyticsDetailVO();
        result.setOrderNumber(row.getOrderNumber());
        result.setSkuId(row.getSkuId());
        result.setSkuCode(row.getSkuCode());
        result.setProductName(row.getProductName());
        result.setCategoryId(row.getCategoryId());
        result.setCategoryName(row.getCategoryName());
        result.setQuantity(row.getQuantity());
        result.setAmount(row.getAmount());
        result.setOccurredAt(row.getOccurredAt());
        return result;
    }

    private void validateFilters(AnalyticsQuery query) {
        boolean invalidSku = query.getSkuId() != null && query.getSkuId() <= 0;
        boolean invalidCategory = query.getCategoryId() != null && query.getCategoryId() <= 0;
        boolean invalidPage = query.getLimit() < 1 || query.getLimit() > 100
                || query.getOffset() < 0 || query.getOffset() > 10000;
        if (invalidSku || invalidCategory || invalidPage) {
            throw AnalyticsFailure.invalid("商品或品类标识须为正数，每页 1 至 100 条，起点不超过 10000。");
        }
    }

    private void validateRuleFilters(AnalyticsRulePO rule, AnalyticsQuery query) {
        List<String> dimensions = java.util.Arrays.asList(rule.getDimensions().split(","));
        if ((query.getSkuId() != null && !dimensions.contains("SKU"))
                || (query.getCategoryId() != null && !dimensions.contains("CATEGORY"))) {
            throw AnalyticsFailure.invalid("指标 " + rule.getMetricId() + " 不支持所选商品或品类筛选。");
        }
    }

    private void authorize() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()) {
            for (GrantedAuthority authority : authentication.getAuthorities()) {
                if ("ROLE_OPERATOR".equals(authority.getAuthority()) || "ROLE_ADMIN".equals(authority.getAuthority())) {
                    return;
                }
            }
        }
        throw new AccessDeniedException("经营查询需要运营或管理员权限。");
    }
}
