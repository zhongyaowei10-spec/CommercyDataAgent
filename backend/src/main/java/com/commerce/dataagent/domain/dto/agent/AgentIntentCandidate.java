package com.commerce.dataagent.domain.dto.agent;

/** 模型提供的候选及显式覆盖项，必须经 Java 规则与目录校验后才能执行。 */
public class AgentIntentCandidate {
    private String categoryName;
    private String skuName;
    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
    public String getSkuName() { return skuName; }
    public void setSkuName(String skuName) { this.skuName = skuName; }
    private String intent;
    private String metric;
    private String period;
    private java.time.LocalDate startDate;
    private java.time.LocalDate endDate;
    private java.time.Instant rangeStart;
    private java.time.Instant rangeEnd;
    private Long skuId;
    private Long categoryId;
    private Boolean compare;
    private String groupBy;
    private java.util.List<String> overrides = new java.util.ArrayList<>();

    public String getIntent() { return intent; }
    public void setIntent(String intent) { this.intent = intent; }
    public String getMetric() { return metric; }
    public void setMetric(String metric) { this.metric = metric; }
    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }
    public java.time.LocalDate getStartDate() { return startDate; }
    public void setStartDate(java.time.LocalDate startDate) { this.startDate = startDate; }
    public java.time.LocalDate getEndDate() { return endDate; }
    public void setEndDate(java.time.LocalDate endDate) { this.endDate = endDate; }
    public java.time.Instant getRangeStart() { return rangeStart; }
    public void setRangeStart(java.time.Instant rangeStart) { this.rangeStart = rangeStart; }
    public java.time.Instant getRangeEnd() { return rangeEnd; }
    public void setRangeEnd(java.time.Instant rangeEnd) { this.rangeEnd = rangeEnd; }
    public Long getSkuId() { return skuId; }
    public void setSkuId(Long skuId) { this.skuId = skuId; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public Boolean getCompare() { return compare; }
    public void setCompare(Boolean compare) { this.compare = compare; }
    public String getGroupBy() { return groupBy; }
    public void setGroupBy(String groupBy) { this.groupBy = groupBy; }
    public java.util.List<String> getOverrides() { return overrides; }
    public void setOverrides(java.util.List<String> overrides) { this.overrides = overrides; }
}

