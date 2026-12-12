package com.commerce.dataagent.domain.rule.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgentRunTimingTest {
    @Test void fixedBusinessClockDoesNotFreezeElapsedTime() {
        AgentRunState run=new AgentRunState();Instant time=Instant.parse("2026-12-12T04:00:00Z");run.setStartedAt(time);
        run.setStartedNanos(System.nanoTime()-50_000_000);
        assertTrue(AgentRunTiming.elapsedMillis(run,Clock.fixed(time,ZoneOffset.UTC))>=50);
    }
}
