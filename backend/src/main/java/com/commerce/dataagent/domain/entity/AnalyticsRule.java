package com.commerce.dataagent.domain.entity;

import lombok.Data;

/**
 * 经营分析指标规则的持久化实体，版本由查询上下文指定。
 */
@Data
public class AnalyticsRule {
    private String dataset = "ORDER_ITEMS";
    private String dimensions = "DAY,SKU,CATEGORY";
    private Long skuFilter;
    private Long categoryFilter;

    private String metricId;
    private String label;
    private String eventType;
    private String timeField;
    private String valueField;
    private String aggregation;
    private String operation;
    private String leftMetric;
    private String rightMetric;
}
