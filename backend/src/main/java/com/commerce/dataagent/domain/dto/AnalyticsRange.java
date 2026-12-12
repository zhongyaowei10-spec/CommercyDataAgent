package com.commerce.dataagent.domain.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 经营分析使用的 UTC 半开时间区间，起点包含、终点不包含。 */
@Getter
@AllArgsConstructor
public class AnalyticsRange {
    private final Instant start;
    private final Instant end;

    /** 将整个区间向前平移七天，用于上周同一时段比较。 */
    public AnalyticsRange previousWeek() {
        return new AnalyticsRange(start.minus(7, ChronoUnit.DAYS), end.minus(7, ChronoUnit.DAYS));
    }
}
