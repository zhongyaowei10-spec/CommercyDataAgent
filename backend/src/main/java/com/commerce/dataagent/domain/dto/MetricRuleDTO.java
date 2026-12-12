package com.commerce.dataagent.domain.dto;

import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** 草稿和接口间传输的指标规则，物理字段必须通过业务白名单校验。 */
@Getter
@Setter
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
}
