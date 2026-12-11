package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;
import java.util.Map;
import com.commerce.dataagent.domain.dto.AnalyticsRange;

public class AnalyticsComparisonVO {
    private String ruleVersion;
    private AnalyticsRange range;
    private Map<String, BigDecimal> previousMetrics;
    private BigDecimal paidDifference;
    private BigDecimal paidChangePercent;
    private String percentageMessage;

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

    public Map<String, BigDecimal> getPreviousMetrics() {
        return previousMetrics;
    }

    public void setPreviousMetrics(Map<String, BigDecimal> previousMetrics) {
        this.previousMetrics = previousMetrics;
    }

    public BigDecimal getPaidDifference() {
        return paidDifference;
    }

    public void setPaidDifference(BigDecimal paidDifference) {
        this.paidDifference = paidDifference;
    }

    public BigDecimal getPaidChangePercent() {
        return paidChangePercent;
    }

    public void setPaidChangePercent(BigDecimal paidChangePercent) {
        this.paidChangePercent = paidChangePercent;
    }

    public String getPercentageMessage() {
        return percentageMessage;
    }

    public void setPercentageMessage(String percentageMessage) {
        this.percentageMessage = percentageMessage;
    }
}
