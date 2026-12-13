package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 本轮确认或待补的问数条件，时间按 UTC 半开区间返回。 */
@Getter
@Setter
public class AgentConditionsVO {
    /** 指标标识，关联当前规则版本中的指标定义。 */
    private String metric;
    /** 实际采用的授权业务筛选，不包含SQL片段。 */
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
