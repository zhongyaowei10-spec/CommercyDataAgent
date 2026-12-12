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

    private LocalDate startDate;
    private LocalDate endDate;
    private String period = "RECENT_7_DAYS";
    private Long skuId;
    private Long categoryId;
    private boolean compare;
    private String metric = "paidAmount";
    /** 每页默认 50 条，实际范围由业务服务校验。 */
    private int limit = 50;
    private int offset;
}
