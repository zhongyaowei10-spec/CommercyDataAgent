package com.commerce.dataagent.domain.rule.business;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

/** 后台按自然日筛选时的 Asia/Shanghai 左闭右开边界。 */
public final class TimeRangeRules {

    private static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Shanghai");

    private TimeRangeRules() {
    }

    public static Instant start(String date) {
        LocalDate parsed = parse(date);
        return parsed == null ? null : parsed.atStartOfDay(REPORT_ZONE).toInstant();
    }

    /** 结束日为包含当天的自然日，因此边界取次日零点。 */
    public static Instant endExclusive(String date) {
        LocalDate parsed = parse(date);
        return parsed == null ? null : parsed.plusDays(1).atStartOfDay(REPORT_ZONE).toInstant();
    }

    private static LocalDate parse(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(date.strip());
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException("日期须为 yyyy-MM-dd 格式。");
        }
    }
}
