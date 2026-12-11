package com.commerce.dataagent.domain.vo.agent;

public class AgentConditionsVO {
    private String metric;
    private java.time.Instant rangeStart;
    private java.time.Instant rangeEnd;
    private Long skuId;
    private Long categoryId;
    private boolean compare;
    private String groupBy;

    public String getMetric() { return metric; }
    public void setMetric(String metric) { this.metric = metric; }
    public java.time.Instant getRangeStart() { return rangeStart; }
    public void setRangeStart(java.time.Instant rangeStart) { this.rangeStart = rangeStart; }
    public java.time.Instant getRangeEnd() { return rangeEnd; }
    public void setRangeEnd(java.time.Instant rangeEnd) { this.rangeEnd = rangeEnd; }
    public Long getSkuId() { return skuId; }
    public void setSkuId(Long skuId) { this.skuId = skuId; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public boolean getCompare() { return compare; }
    public void setCompare(boolean compare) { this.compare = compare; }
    public String getGroupBy() { return groupBy; }
    public void setGroupBy(String groupBy) { this.groupBy = groupBy; }
}

