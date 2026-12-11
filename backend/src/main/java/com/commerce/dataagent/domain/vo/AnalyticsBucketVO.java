package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;

public class AnalyticsBucketVO {
    private String key;
    private String label;
    private BigDecimal value;

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public BigDecimal getValue() {
        return value;
    }

    public void setValue(BigDecimal value) {
        this.value = value;
    }
}
