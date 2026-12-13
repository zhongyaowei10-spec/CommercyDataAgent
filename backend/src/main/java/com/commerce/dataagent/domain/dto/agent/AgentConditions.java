package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 已确认或待补条件；实际时刻为 UTC 半开区间，缺失字段表示尚未指定。 */
@Getter
@Setter
public class AgentConditions {
    /** 指标标识，关联当前规则版本中的指标定义。 */
    private String metric;
    private java.util.List<com.commerce.dataagent.domain.dto.sql.SqlTaskFilter> filters = new java.util.ArrayList<>();
    /** 统计区间起点，UTC 时刻，包含该时刻。 */
    private java.time.Instant rangeStart;
    /** 统计区间终点，UTC 时刻，不包含该时刻。 */
    private java.time.Instant rangeEnd;
    /** SKU 规格标识；查询条件中为空表示不限定规格。 */
    private Long skuId;
    /** 商品主分类标识；查询条件中为空表示不限定分类。 */
    private Long categoryId;
    /** 是否启用与上周同期的指标比较。 */
    private boolean compare;
    /** 结果分组维度标识，如 DAY、CATEGORY、SKU。 */
    private String groupBy;
}
