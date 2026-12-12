package com.commerce.dataagent.domain.entity;

import lombok.Data;

/**
 * 知识草稿中指标规则的持久化实体。
 */
@Data
public class KnowledgeRule {
    private long draftId;
    private String metricId;
    private String label;
    private String eventType;
    private String timeField;
    private String valueField;
    private String aggregation;
    private String operation;
    private String leftMetric;
    private String rightMetric;
    private String dataset;
    private Long skuFilter;
    private Long categoryFilter;
    private String dimensions;
}
