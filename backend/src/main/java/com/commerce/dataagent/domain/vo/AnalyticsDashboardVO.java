package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import com.commerce.dataagent.domain.dto.AnalyticsRange;

public class AnalyticsDashboardVO {
    private Map<String, String> metricMessages;

    public Map<String, String> getMetricMessages() {
        return metricMessages;
    }

    public void setMetricMessages(Map<String, String> metricMessages) {
        this.metricMessages = metricMessages;
    }

    private String ruleVersion;
    private AnalyticsRange range;
    private Map<String, BigDecimal> metrics;
    private AnalyticsComparisonVO comparison;
    private List<AnalyticsBucketVO> trend;
    private List<AnalyticsBucketVO> categoryRanking;
    private List<AnalyticsBucketVO> productRanking;
    private Instant queriedAt;
    private Instant dataUpdatedAt;
    private long pendingShipment;
    private long pendingRefund;

    public String getRuleVersion() {
        return ruleVersion;
    }

    public void setRuleVersion(String ruleVersion) {
        this.ruleVersion = ruleVersion;
    }

    public AnalyticsRange getRange() {
        return range;
    }

    public void setRange(AnalyticsRange range) {
        this.range = range;
    }

    public Map<String, BigDecimal> getMetrics() {
        return metrics;
    }

    public void setMetrics(Map<String, BigDecimal> metrics) {
        this.metrics = metrics;
    }

    public AnalyticsComparisonVO getComparison() {
        return comparison;
    }

    public void setComparison(AnalyticsComparisonVO comparison) {
        this.comparison = comparison;
    }

    public List<AnalyticsBucketVO> getTrend() {
        return trend;
    }

    public void setTrend(List<AnalyticsBucketVO> trend) {
        this.trend = trend;
    }

    public List<AnalyticsBucketVO> getCategoryRanking() {
        return categoryRanking;
    }

    public void setCategoryRanking(List<AnalyticsBucketVO> categoryRanking) {
        this.categoryRanking = categoryRanking;
    }

    public List<AnalyticsBucketVO> getProductRanking() {
        return productRanking;
    }

    public void setProductRanking(List<AnalyticsBucketVO> productRanking) {
        this.productRanking = productRanking;
    }

    public Instant getQueriedAt() {
        return queriedAt;
    }

    public void setQueriedAt(Instant queriedAt) {
        this.queriedAt = queriedAt;
    }

    public Instant getDataUpdatedAt() {
        return dataUpdatedAt;
    }

    public void setDataUpdatedAt(Instant dataUpdatedAt) {
        this.dataUpdatedAt = dataUpdatedAt;
    }

    public long getPendingShipment() {
        return pendingShipment;
    }

    public void setPendingShipment(long pendingShipment) {
        this.pendingShipment = pendingShipment;
    }

    public long getPendingRefund() {
        return pendingRefund;
    }

    public void setPendingRefund(long pendingRefund) {
        this.pendingRefund = pendingRefund;
    }
}
