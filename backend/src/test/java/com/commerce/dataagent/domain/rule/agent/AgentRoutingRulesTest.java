package com.commerce.dataagent.domain.rule.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgentRoutingRulesTest {
    private final AgentRoutingRules rules = new AgentRoutingRules(new AnalyticsTimeRanges(
            Clock.fixed(Instant.parse("2026-12-11T04:00:00Z"), ZoneOffset.UTC)));
    private final Set<String> metrics = Set.of("paidAmount", "paidOrders", "quantity", "refundAmount");

    @Test
    void ambiguityKeepsDraftAndConfirmationOnlySuppliesMetric() {
        AgentRunState run = base();
        AgentIntentCandidate ambiguous = new AgentIntentCandidate();
        ambiguous.setIntent("CLARIFY");
        ambiguous.setPeriod("THIS_WEEK");
        ambiguous.setOverrides(List.of("time"));
        run.setCandidate(ambiguous);
        rules.validate(run, metrics);
        assertEquals(RouteDecision.CLARIFY, run.getRoute());
        assertNull(run.getConfirmed().getRangeStart());
        Instant frozen = run.getResolved().getRangeEnd();
        run.setDraft(run.getResolved());
        AgentIntentCandidate confirm = candidate("paidAmount");
        confirm.setOverrides(List.of("metric"));
        run.setCandidate(confirm);
        rules.validate(run, metrics);
        assertEquals(RouteDecision.QUERY, run.getRoute());
        assertEquals(frozen, run.getResolved().getRangeEnd());
        assertNull(run.getConfirmed().getMetric());
    }

    @Test
    void rejectsUnknownMetricsDatesAndUnsafeOverridesButDistinguishesMissingData() {
        for (String metric : List.of("orders.password", "SUM(amount)", "conversionRate")) {
            AgentRunState run = base();
            run.setCandidate(candidate(metric));
            rules.validate(run, metrics);
            assertEquals("conversionRate".equals(metric) ? RouteDecision.MISSING_DATA : RouteDecision.CLARIFY, run.getRoute());
        }
        AgentRunState run = base();
        run.setCandidate(candidate("paidAmount"));
        run.getCandidate().setOverrides(List.of("sql"));
        rules.validate(run, metrics);
        assertEquals(RouteDecision.CLARIFY, run.getRoute());
        run.getCandidate().setOverrides(List.of("metric", "time"));
        run.getCandidate().setRangeStart(Instant.parse("2026-12-12T00:00:00Z"));
        run.getCandidate().setRangeEnd(Instant.parse("2026-12-11T00:00:00Z"));
        rules.validate(run, metrics);
        assertEquals(RouteDecision.CLARIFY, run.getRoute());
    }

    @Test
    void retrievalFailureNeedsUniqueExactAliasAndRetryKeepsResolvedTime() {
        AgentRunState run = base();
        run.setCandidate(candidate("paidAmount"));
        run.setRetrievalFailed(true);
        rules.validate(run, metrics);
        assertEquals(RouteDecision.RETRYABLE_FAILURE, run.getRoute());
        run.setExactMetric("paidAmount");
        rules.validate(run, metrics);
        assertEquals(RouteDecision.QUERY, run.getRoute());
        assertEquals(Instant.parse("2026-12-11T04:00:00Z"), run.getResolved().getRangeEnd());
        run.setRetryOf(12L);
        run.getCandidate().setPeriod("YESTERDAY");
        run.getCandidate().setOverrides(List.of("metric", "time"));
        rules.validate(run, metrics);
        assertEquals(Instant.parse("2026-12-11T04:00:00Z"), run.getResolved().getRangeEnd());
    }

    private AgentRunState base() {
        AgentRunState state = new AgentRunState();
        return state;
    }

    @Test
    void pendingMetricCannotBeBypassedByFollowupThatOnlyChangesCategoryOrGrouping() {
        AgentRunState run = base();
        run.getConfirmed().setMetric("paidAmount");
        AgentIntentCandidate ambiguous = candidate("paidAmount");
        ambiguous.setMetric(null);
        ambiguous.setIntent("CLARIFY");
        ambiguous.setOverrides(List.of("time"));
        run.setCandidate(ambiguous);
        rules.validate(run, metrics);
        assertEquals(List.of("metric"), run.getPendingFields());
        run.setDraft(run.getResolved());
        AgentIntentCandidate follow = new AgentIntentCandidate();
        follow.setIntent("QUERY"); follow.setGroupBy("DAY"); follow.setOverrides(List.of("group"));
        run.setCandidate(follow);
        rules.validate(run, metrics);
        assertEquals(RouteDecision.CLARIFY, run.getRoute());
        assertTrue(run.getPendingFields().contains("metric"));
    }
    private AgentIntentCandidate candidate(String metric) {
        AgentIntentCandidate candidate = new AgentIntentCandidate();
        candidate.setIntent("QUERY");
        candidate.setMetric(metric);
        candidate.setPeriod("THIS_WEEK");
        candidate.setOverrides(List.of("metric", "time"));
        return candidate;
    }
}
