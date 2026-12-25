package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PostgresDialectPolicyTest {
    private final SqlPolicy policy = new SqlPolicy();
    private final SqlCatalogSnapshot catalog = new SqlCatalogSnapshot("S1", "V1", "analytics_query",
            Map.of("q_order_events", Set.of("amount", "occurred_at", "event_type", "order_id")), List.of(), Map.of());

    @Test
    void acceptsPgTimezoneDateCastAndChecksAllParameters() {
        String sql = "SELECT CAST(e.occurred_at AT TIME ZONE ? AS DATE) AS dimension FROM analytics_query.q_order_events e";
        assertDoesNotThrow(() -> policy.validate(sql, catalog, List.of("Asia/Shanghai")));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(sql, catalog, List.of()));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(sql.replace("occurred_at", "password_hash"), catalog, List.of("Asia/Shanghai")));
    }

    @Test
    void acceptsPgNumericAndQuotedLowercaseIdentifiers() {
        assertDoesNotThrow(() -> policy.validate("SELECT CAST(amount AS NUMERIC(20,2)) AS value FROM q_order_events", catalog, List.of()));
        assertDoesNotThrow(() -> policy.validate("SELECT \"amount\" FROM \"analytics_query\".\"q_order_events\"", catalog, List.of()));
        assertThrows(IllegalArgumentException.class, () -> policy.validate("SELECT \"Amount\" FROM q_order_events", catalog, List.of()));
        assertThrows(IllegalArgumentException.class, () -> policy.validate("SELECT CAST(amount AS numeric(99,2)) FROM q_order_events", catalog, List.of()));
    }

    @Test
    void rejectsMysqlDialectUnsafePgTypesAndFunctions() {
        for (String sql : List.of("SELECT IFNULL(amount,0) FROM q_order_events", "SELECT DATE_FORMAT(occurred_at,?) FROM q_order_events",
                "SELECT `amount` FROM q_order_events", "SELECT amount::regclass FROM q_order_events",
                "SELECT amount FROM commerce.q_order_events", "SELECT pg_read_file(?) FROM q_order_events",
                "WITH x AS (DELETE FROM q_order_events RETURNING amount) SELECT amount FROM x")) {
            assertThrows(IllegalArgumentException.class, () -> policy.validate(sql, catalog, List.of("x")), sql);
        }
    }

    @Test
    void qualifiedTableMustNotResolveToAnUnqualifiedCte() {
        String sql = "WITH hidden AS (SELECT amount FROM q_order_events) SELECT amount FROM analytics_query.hidden";
        assertThrows(IllegalArgumentException.class, () -> policy.validate(sql, catalog, List.of()));
        assertDoesNotThrow(() -> policy.validate("WITH hidden AS (SELECT amount FROM q_order_events) SELECT amount FROM hidden", catalog, List.of()));
    }

    @Test
    void provesDailyMetricZoneAndEventFieldWithoutLooseningPredicates() {
        SqlCandidate candidate = new SqlCandidate();
        candidate.setSql("SELECT CAST(e.occurred_at AT TIME ZONE ? AS DATE) AS dimension,COALESCE(SUM(i.unit_price*i.quantity),0) AS value "
                + "FROM q_order_events e JOIN q_orders o ON o.id=e.order_id JOIN q_order_items i ON i.order_id=o.id "
                + "WHERE e.event_type=? AND e.occurred_at>=? AND e.occurred_at<? GROUP BY dimension");
        candidate.setParameters(SqlParameters.fromLegacy(List.of("Asia/Shanghai", "PAYMENT", "2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")));
        SqlMetricCheck check = new SqlMetricCheck(); check.setColumn("value"); check.setMetric("paidAmount"); check.setGroupBy("DAY");
        check.setStart(Instant.parse("2026-12-09T00:00:00Z")); check.setEnd(Instant.parse("2026-12-10T00:00:00Z"));
        candidate.setMetricChecks(List.of(check));
        AnalyticsRule rule = new AnalyticsRule(); rule.setMetricId("paidAmount"); rule.setEventType("PAYMENT");
        rule.setTimeField("EVENT_OCCURRED_AT"); rule.setValueField("LINE_AMOUNT"); rule.setAggregation("SUM");
        PublishedMetricPolicy metrics = new PublishedMetricPolicy();
        assertDoesNotThrow(() -> metrics.validate(candidate, List.of(rule)));
        candidate.setParameters(SqlParameters.fromLegacy(List.of("UTC", "PAYMENT", "2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")));
        assertThrows(IllegalArgumentException.class, () -> metrics.validate(candidate, List.of(rule)));
    }
}
