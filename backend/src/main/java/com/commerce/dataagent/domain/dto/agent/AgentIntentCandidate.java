package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 模型提供的候选及显式覆盖项，必须经 Java 规则与目录校验后才能执行。 */
@Getter
@Setter
public class AgentIntentCandidate {
    /** 商品主分类的展示名称。 */
    private String categoryName;
    /** 用户提及的 SKU 名称，须解析为唯一授权规格。 */
    private String skuName;
    /** 模型建议的意图，仍须经过服务端规则和路由校验。 */
    private String intent;
    /** 指标标识，关联当前规则版本中的指标定义。 */
    private String metric;
    /** 相对日期范围标识，由服务端转换为绝对统计区间。 */
    private String period;
    /** 按北京时间解释的起始日期。 */
    private java.time.LocalDate startDate;
    /** 按北京时间解释的结束日期，转换区间时包含当天。 */
    private java.time.LocalDate endDate;
    /** 统计区间起点，UTC 时刻，包含该时刻。 */
    private java.time.Instant rangeStart;
    /** 统计区间终点，UTC 时刻，不包含该时刻。 */
    private java.time.Instant rangeEnd;
    /** SKU 规格标识；查询条件中为空表示不限定规格。 */
    private Long skuId;
    /** 商品主分类标识；查询条件中为空表示不限定分类。 */
    private Long categoryId;
    /** null 表示本轮未明确指定比较意图，false 表示明确不比较。 */
    private Boolean compare;
    /** 结果分组维度标识，如 DAY、CATEGORY、SKU。 */
    private String groupBy;
    /** 仅显式确认的覆盖项才可替换会话中已有条件。 */
    private java.util.List<String> overrides = new java.util.ArrayList<>();
}
