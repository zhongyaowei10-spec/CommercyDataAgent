package com.commerce.dataagent.domain.rule.business;

import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 自然日筛选按 Asia/Shanghai 左闭右开，数据库仍保存 UTC。 */
class TimeRangeRulesTest {

    @Test
    void convertsShanghaiDayToUtcBoundaries() {
        assertEquals(Instant.parse("2026-12-08T16:00:00Z"), TimeRangeRules.start("2026-12-09"));
        assertEquals(Instant.parse("2026-12-09T16:00:00Z"), TimeRangeRules.endExclusive("2026-12-09"));
    }

    @Test
    void rejectsInvalidDate() {
        assertThrows(IllegalArgumentException.class, () -> TimeRangeRules.start("2026/12/09"));
        assertThrows(IllegalArgumentException.class, () -> TimeRangeRules.endExclusive("2026-02-30"));
    }
}
