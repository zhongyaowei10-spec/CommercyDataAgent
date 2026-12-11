package com.commerce.dataagent.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.AnalyticsRange;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AnalyticsTimeRangesTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T04:00:00Z"), ZoneOffset.UTC);

    @Test
    void exactDrillDownRangeDoesNotMoveWithClock() {
        AnalyticsQuery query = new AnalyticsQuery();
        query.setPeriod("THIS_WEEK");
        query.setRangeStart(Instant.parse("2026-12-06T16:00:00Z"));
        query.setRangeEnd(Instant.parse("2026-12-09T04:00:00Z"));
        Clock nextWeek = Clock.fixed(Instant.parse("2026-12-15T08:00:00Z"), ZoneOffset.UTC);
        AnalyticsRange range = new AnalyticsTimeRanges(nextWeek).resolve(query);
        assertEquals(query.getRangeStart(), range.getStart());
        assertEquals(query.getRangeEnd(), range.getEnd());
    }

    @Test
    void weekStartsOnMondayAndComparisonEndsAtSameWeekdayAndTime() {
        AnalyticsQuery query = new AnalyticsQuery();
        query.setPeriod("THIS_WEEK");
        AnalyticsRange current = new AnalyticsTimeRanges(clock).resolve(query);
        assertEquals(Instant.parse("2026-12-06T16:00:00Z"), current.getStart());
        assertEquals(Instant.parse("2026-12-10T04:00:00Z"), current.getEnd());
        AnalyticsRange previous = current.previousWeek();
        assertEquals(Instant.parse("2026-11-29T16:00:00Z"), previous.getStart());
        assertEquals(Instant.parse("2026-12-03T04:00:00Z"), previous.getEnd());
    }

    @Test
    void recentSevenDaysIncludesTodayInBeijing() {
        AnalyticsRange range = new AnalyticsTimeRanges(clock).resolve(new AnalyticsQuery());
        assertEquals(Instant.parse("2026-12-03T16:00:00Z"), range.getStart());
        assertEquals(Instant.parse("2026-12-10T16:00:00Z"), range.getEnd());
    }

    @Test
    void divisionByZeroCannotProduceAPercentage() {
        assertNull(MetricCalculator.calculate("RATIO", new BigDecimal("318"), BigDecimal.ZERO));
        assertEquals(0, new BigDecimal("218").compareTo(
                MetricCalculator.changePercent(new BigDecimal("318"), new BigDecimal("100"))));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                MetricCalculator.calculate("SUBTRACT", new BigDecimal("318"), new BigDecimal("318"))));
    }

    @Test
    void invalidPeriodAndPartialDatesAreRejected() {
        AnalyticsQuery query = new AnalyticsQuery();
        query.setPeriod("UNKNOWN");
        assertThrows(RuntimeException.class, () -> new AnalyticsTimeRanges(clock).resolve(query));
        query.setPeriod("RECENT_7_DAYS");
        query.setStartDate(java.time.LocalDate.parse("2026-12-09"));
        assertThrows(RuntimeException.class, () -> new AnalyticsTimeRanges(clock).resolve(query));
    }
}
