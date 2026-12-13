package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PublishedMetricPolicyTest {
    private final PublishedMetricPolicy policy=new PublishedMetricPolicy();
    private final String sql="SELECT COALESCE(SUM(e.amount),0) AS value FROM q_order_events e WHERE e.event_type=? AND e.occurred_at>=? AND e.occurred_at<?";
    AnalyticsRule rule() {
        AnalyticsRule r=new AnalyticsRule();r.setMetricId("paidAmount");r.setEventType("PAYMENT");r.setTimeField("EVENT_OCCURRED_AT");r.setValueField("LINE_AMOUNT");r.setAggregation("SUM");return r;
    }
    SqlCandidate candidate() {
        SqlCandidate c=new SqlCandidate();c.setSql(sql);c.setParameters(com.commerce.dataagent.domain.rule.sql.SqlParameters.fromLegacy(List.of("PAYMENT","2026-12-09 00:00:00","2026-12-10 00:00:00")));
        SqlMetricCheck m=new SqlMetricCheck();m.setColumn("value");m.setMetric("paidAmount");m.setStart(Instant.parse("2026-12-09T00:00:00Z"));m.setEnd(Instant.parse("2026-12-10T00:00:00Z"));c.setMetricChecks(List.of(m));return c;
    }
    @Test void acceptsProvenEventSumWithSamePublishedTimeAndRange() {
        assertDoesNotThrow(()->policy.validate(candidate(),List.of(rule())));
    }
    @Test void rejectsWrongTimeEventRangeAndUnstatedFilters() {
        SqlCandidate c=candidate();c.setParameters(com.commerce.dataagent.domain.rule.sql.SqlParameters.fromLegacy(List.of("REFUND","2026-12-09 00:00:00","2026-12-10 00:00:00")));
        assertThrows(IllegalArgumentException.class,()->policy.validate(c,List.of(rule())));
        c.setParameters(candidate().getParameters());c.getMetricChecks().getFirst().setSkuId(1L);
        assertThrows(IllegalArgumentException.class,()->policy.validate(c,List.of(rule())));
        AnalyticsRule r=rule();r.setTimeField("ORDER_CREATED_AT");
        assertThrows(IllegalArgumentException.class,()->policy.validate(candidate(),List.of(r)));
        SqlCandidate wrong=candidate();wrong.setSql(sql.replace("e.occurred_at<?","e.occurred_at<=?"));
        assertThrows(IllegalArgumentException.class,()->policy.validate(wrong,List.of(rule())));
    }
    @Test void rejectsAmountDuplicatedByOrderItemFanout() {
        SqlCandidate c=candidate();c.setSql(sql.replace("WHERE","JOIN q_orders o ON o.id=e.order_id JOIN q_order_items i ON i.order_id=o.id WHERE"));
        assertThrows(IllegalArgumentException.class,()->policy.validate(c,List.of(rule())));
    }
    @Test void acceptsSnapshotLineAmountAndCategoryGrouping() {
        SqlCandidate c=candidate(); c.setSql("SELECT i.category_id AS dimension,COALESCE(SUM(i.unit_price*i.quantity),0) AS value FROM q_order_events e JOIN q_orders o ON o.id=e.order_id JOIN q_order_items i ON i.order_id=o.id WHERE e.event_type=? AND e.occurred_at>=? AND e.occurred_at<? GROUP BY i.category_id");
        c.getMetricChecks().getFirst().setGroupBy("CATEGORY");
        assertDoesNotThrow(()->policy.validate(c,List.of(rule())));
    }
}
