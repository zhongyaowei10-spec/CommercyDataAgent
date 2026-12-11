package com.commerce.dataagent.domain.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

public class AnalyticsRange {
    private final Instant start;
    private final Instant end;

    public AnalyticsRange(Instant start, Instant end) {
        this.start = start;
        this.end = end;
    }

    public Instant getStart() {
        return start;
    }

    public Instant getEnd() {
        return end;
    }

    public AnalyticsRange previousWeek() {
        return new AnalyticsRange(start.minus(7, ChronoUnit.DAYS), end.minus(7, ChronoUnit.DAYS));
    }
}
