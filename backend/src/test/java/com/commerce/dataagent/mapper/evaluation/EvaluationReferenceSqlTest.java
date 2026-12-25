package com.commerce.dataagent.mapper.evaluation;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationReferenceSqlTest {
    @Test void bindsPlaceholdersAsMyBatisParametersAndAppliesRowLimit() {
        String sql = EvaluationReferenceSql.bounded(
                "SELECT id, name FROM orders WHERE status = ? AND customer_id = ?",
                List.of("PAID", 1L));
        assertEquals("SELECT * FROM (SELECT id, name FROM orders WHERE status = #{parameters[0],jdbcType=OTHER} "
                + "AND customer_id = #{parameters[1],jdbcType=OTHER}) AS evaluation_reference LIMIT 5001", sql);
        assertFalse(sql.contains("?"));
    }

    @Test void ignoresQuestionMarksInsideQuotesAndIdentifiers() {
        String sql = EvaluationReferenceSql.bounded("SELECT '?' AS marker, \"a?b\" FROM orders", List.of());
        assertTrue(sql.contains("'?'"));
        assertTrue(sql.contains("\"a?b\""));
    }

    @Test void rejectsParameterMismatchAndMyBatisExpressions() {
        for (String sql : List.of(
                "SELECT id FROM orders WHERE id = ?",
                "SELECT id FROM orders WHERE id = ? AND status = ?",
                "SELECT id FROM orders WHERE id = ?")) {
            List<Object> parameters = sql.contains("status") ? List.of(1L) : List.of();
            assertThrows(IllegalArgumentException.class, () -> EvaluationReferenceSql.bounded(sql, parameters));
        }
        assertThrows(IllegalArgumentException.class,
                () -> EvaluationReferenceSql.bounded("SELECT ${secret} FROM orders", List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> EvaluationReferenceSql.bounded("SELECT #{secret} FROM orders", List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> EvaluationReferenceSql.bounded("SELECT id FROM orders -- comment", List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> EvaluationReferenceSql.bounded("SELECT id FROM orders WHERE id = ?", List.of(1L, 2L)));
        assertThrows(IllegalArgumentException.class,
                () -> EvaluationReferenceSql.bounded("SELECT id FROM orders WHERE name = 'unclosed", List.of()));
    }

    @Test void providerReadsAnnotatedArguments() {
        String sql = EvaluationReferenceSql.select(Map.of(
                "sql", "SELECT SUM(amount) AS value FROM order_events WHERE event_type = ?",
                "parameters", List.of("PAYMENT")));
        assertTrue(sql.endsWith("LIMIT 5001"));
        assertTrue(sql.contains("#{parameters[0],jdbcType=OTHER}"));
    }
}
