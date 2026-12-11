package com.commerce.dataagent.domain.rule.analytics;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.AnalyticsRange;
import com.commerce.dataagent.exception.AnalyticsFailure;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/** 将经营查询区间解析为北京时间业务口径对应的 UTC 半开区间。 */
@Component
public class AnalyticsTimeRanges {
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final Clock clock;

    public AnalyticsTimeRanges(Clock clock) {
        this.clock = clock;
    }

    public AnalyticsRange resolve(AnalyticsQuery query) {
        if (query.getRangeStart() != null || query.getRangeEnd() != null) {
            Instant start = query.getRangeStart();
            Instant end = query.getRangeEnd();
            if (start == null || end == null || end.isBefore(start)
                    || start.isBefore(Instant.parse("1999-12-31T16:00:00Z"))
                    || end.isAfter(Instant.parse("2100-12-31T16:00:00Z"))
                    || ChronoUnit.SECONDS.between(start, end) > 366L * 86400) {
                throw AnalyticsFailure.invalid("明细起止时刻无效，范围不能超过 366 天。");
            }
            return new AnalyticsRange(start, end);
        }
        if ((query.getStartDate() == null) != (query.getEndDate() == null)) {
            throw AnalyticsFailure.invalid("请同时选择开始日期和结束日期。");
        }
        if (query.getStartDate() != null) {
            return dates(query.getStartDate(), query.getEndDate());
        }
        LocalDate today = LocalDate.now(clock.withZone(BUSINESS_ZONE));
        if (query.getPeriod() == null) {
            throw AnalyticsFailure.invalid("请选择统计区间。");
        }
        switch (query.getPeriod()) {
            case "THIS_WEEK":
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                return new AnalyticsRange(monday.atStartOfDay(BUSINESS_ZONE).toInstant(), clock.instant());
            case "RECENT_7_DAYS":
                return dates(today.minusDays(6), today);
            default:
                throw AnalyticsFailure.invalid("统计区间只支持日期范围、最近七天或本周同期。");
        }
    }

    private AnalyticsRange dates(LocalDate start, LocalDate end) {
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > 365
                || start.getYear() < 2000 || end.getYear() > 2100) {
            throw AnalyticsFailure.invalid("请选择 2000 至 2100 年之间且不超过 366 天的有效区间。");
        }
        Instant lower = start.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant upper = end.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        return new AnalyticsRange(lower, upper);
    }
}
