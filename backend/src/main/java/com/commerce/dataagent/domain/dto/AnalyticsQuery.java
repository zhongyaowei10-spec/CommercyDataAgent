package com.commerce.dataagent.domain.dto;

import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

/** 经营分析查询条件；缺省查询最近七天，精确区间用于固定下钻范围。 */
@Getter
@Setter
public class AnalyticsQuery {
    /** 精确 UTC 区间起点，包含该时刻；与 rangeEnd 同时提供。 */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant rangeStart;
    /** 精确 UTC 区间终点，不包含该时刻。 */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant rangeEnd;

    /** 为空时使用当前可读版本，下钻时沿用看板返回的版本。 */
    private String ruleVersion;

    /** 按北京时间解释的起始日期。 */
    private LocalDate startDate;
    /** 按北京时间解释的结束日期，转换区间时包含当天。 */
    private LocalDate endDate;
    /** 相对日期范围标识，由服务端转换为绝对统计区间。 */
    private String period = "RECENT_7_DAYS";
    /** SKU 规格标识；查询条件中为空表示不限定规格。 */
    private Long skuId;
    /** 商品主分类标识；查询条件中为空表示不限定分类。 */
    private Long categoryId;
    /** 是否启用与上周同期的指标比较。 */
    private boolean compare;
    /** 指标标识，关联当前规则版本中的指标定义。 */
    private String metric = "paidAmount";
    /** 每页默认 50 条，实际范围由业务服务校验。 */
    private int limit = 50;
    /** 分页跳过的记录数，从零开始。 */
    private int offset;
}
