package com.commerce.dataagent.domain.dto;

import java.time.LocalDate;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;

public class AnalyticsQuery {
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant rangeStart;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant rangeEnd;

    public Instant getRangeStart() {
        return rangeStart;
    }

    public void setRangeStart(Instant rangeStart) {
        this.rangeStart = rangeStart;
    }

    public Instant getRangeEnd() {
        return rangeEnd;
    }

    public void setRangeEnd(Instant rangeEnd) {
        this.rangeEnd = rangeEnd;
    }

    private String ruleVersion;

    public String getRuleVersion() {
        return ruleVersion;
    }

    public void setRuleVersion(String ruleVersion) {
        this.ruleVersion = ruleVersion;
    }

    private LocalDate startDate;
    private LocalDate endDate;
    private String period = "RECENT_7_DAYS";
    private Long skuId;
    private Long categoryId;
    private boolean compare;
    private String metric = "paidAmount";
    private int limit = 50;
    private int offset;

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public String getPeriod() {
        return period;
    }

    public void setPeriod(String period) {
        this.period = period;
    }

    public Long getSkuId() {
        return skuId;
    }

    public void setSkuId(Long skuId) {
        this.skuId = skuId;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public boolean getCompare() {
        return compare;
    }

    public void setCompare(boolean compare) {
        this.compare = compare;
    }

    public String getMetric() {
        return metric;
    }

    public void setMetric(String metric) {
        this.metric = metric;
    }

    public int getLimit() {
        return limit;
    }

    public void setLimit(int limit) {
        this.limit = limit;
    }

    public int getOffset() {
        return offset;
    }

    public void setOffset(int offset) {
        this.offset = offset;
    }
}
