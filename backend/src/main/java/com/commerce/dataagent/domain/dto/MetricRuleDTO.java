package com.commerce.dataagent.domain.dto;

import java.util.List;

public class MetricRuleDTO {
    private String metricId;
    private String label;
    private String eventType;
    private String timeField;
    private String valueField;
    private String aggregation;
    private String operation;
    private String leftMetric;
    private String rightMetric;
    private String dataset = "ORDER_ITEMS";
    private List<String> dimensions = List.of("DAY", "SKU", "CATEGORY");
    private Long skuFilter;
    private Long categoryFilter;

    public String getMetricId() {
        return metricId;
    }

    public void setMetricId(String metricId) {
        this.metricId = metricId;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getTimeField() {
        return timeField;
    }

    public void setTimeField(String timeField) {
        this.timeField = timeField;
    }

    public String getValueField() {
        return valueField;
    }

    public void setValueField(String valueField) {
        this.valueField = valueField;
    }

    public String getAggregation() {
        return aggregation;
    }

    public void setAggregation(String aggregation) {
        this.aggregation = aggregation;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getLeftMetric() {
        return leftMetric;
    }

    public void setLeftMetric(String leftMetric) {
        this.leftMetric = leftMetric;
    }

    public String getRightMetric() {
        return rightMetric;
    }

    public void setRightMetric(String rightMetric) {
        this.rightMetric = rightMetric;
    }

    public String getDataset() {
        return dataset;
    }

    public void setDataset(String dataset) {
        this.dataset = dataset;
    }

    public List<String> getDimensions() {
        return dimensions;
    }

    public void setDimensions(List<String> dimensions) {
        this.dimensions = dimensions;
    }

    public Long getSkuFilter() {
        return skuFilter;
    }

    public void setSkuFilter(Long skuFilter) {
        this.skuFilter = skuFilter;
    }

    public Long getCategoryFilter() {
        return categoryFilter;
    }

    public void setCategoryFilter(Long categoryFilter) {
        this.categoryFilter = categoryFilter;
    }
}
