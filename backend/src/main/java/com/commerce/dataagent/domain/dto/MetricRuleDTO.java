package com.commerce.dataagent.domain.dto;

import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** 草稿和接口间传输的指标规则，物理字段必须通过业务白名单校验。 */
@Getter
@Setter
public class MetricRuleDTO {
    /** 指标的稳定业务标识，用于规则引用和结果取值。 */
    private String metricId;
    /** 用于页面或口径说明的展示名称。 */
    private String label;
    /** 纳入统计的成功事件类型，如 PAYMENT 或 REFUND。 */
    private String eventType;
    /** 统计时间的逻辑字段标识，区分成功事件时间和订单创建时间。 */
    private String timeField;
    /** 参与聚合的逻辑数值字段，如成交金额、件数或订单标识。 */
    private String valueField;
    /** 聚合方式，如求和或订单去重计数。 */
    private String aggregation;
    /** 组合指标的运算方式；基础聚合指标可为空。 */
    private String operation;
    /** 组合运算引用的左侧指标标识。 */
    private String leftMetric;
    /** 组合运算引用的右侧指标标识。 */
    private String rightMetric;
    /** 规则使用的逻辑数据集标识。 */
    private String dataset = "ORDER_ITEMS";
    /** 规则允许的分组维度集合。 */
    private List<String> dimensions = List.of("DAY", "SKU", "CATEGORY");
    /** 规则自身固定的 SKU 筛选，不能被请求覆盖为其他规格。 */
    private Long skuFilter;
    /** 规则自身固定的分类筛选，不能被请求覆盖为其他分类。 */
    private Long categoryFilter;
}
