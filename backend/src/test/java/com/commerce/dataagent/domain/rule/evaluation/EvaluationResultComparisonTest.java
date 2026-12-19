package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceContract;
import com.commerce.dataagent.domain.dto.sql.SqlColumn;
import com.commerce.dataagent.domain.dto.sql.SqlResult;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationComparisonResult;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationResultComparisonTest {
    private final EvaluationResultComparison comparison = new EvaluationResultComparison();
    private final JsonMapper json = JsonMapper.builder().build();

    private EvaluationReferenceContract contract(String sql, String parameters, String columnsJson,
            String rowsJson, boolean ordered) {
        String definition = """
                {"sql":%s,"parameters":%s,"columns":%s,"rows":%s,"ordered":%s,"scale":2,"roundingMode":"HALF_UP"}
                """.formatted(json.writeValueAsString(sql), parameters, columnsJson, rowsJson, ordered);
        return EvaluationReferenceContract.from(json.readTree(definition));
    }

    private SqlResult actual(List<SqlColumn> columns, List<List<Object>> rows) {
        return new SqlResult(columns, rows, false, Instant.EPOCH, 1);
    }

    private SqlResult actual(List<SqlColumn> columns, List<List<Object>> rows, boolean truncated) {
        return new SqlResult(columns, rows, truncated, Instant.EPOCH, 1);
    }

    private SqlColumn column(String name, String type, String unit) {
        return new SqlColumn(name, type, unit);
    }

    private void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @Test void amountUsesDecimalPrecisionAndAuditedRounding() {
        EvaluationReferenceContract expected = contract(
                "SELECT SUM(amount) AS paidAmount FROM order_events WHERE event_type = ?",
                "[{\"type\":\"STRING\",\"value\":\"PAYMENT\"}]",
                "[{\"name\":\"paidAmount\",\"type\":\"NEWDECIMAL\",\"unit\":\"CNY\"}]",
                "[[\"1095.00\"]]", false);
        EvaluationComparisonResult exact = comparison.compare(expected,
                actual(List.of(column("value", "DECIMAL", "元")), List.of(List.of(new BigDecimal("1095")))));
        assertTrue(exact.getResultMatch());
        assertTrue(exact.getColumnsMatch());
        assertTrue(exact.getEndToEndPass());

        EvaluationComparisonResult rounded = comparison.compare(expected,
                actual(List.of(column("value", "DECIMAL", "元")), List.of(List.of(new BigDecimal("1095.004")))));
        assertTrue(rounded.getResultMatch());

        EvaluationComparisonResult different = comparison.compare(expected,
                actual(List.of(column("value", "DECIMAL", "元")), List.of(List.of(new BigDecimal("1094.99")))));
        assertFalse(different.getResultMatch());
        assertFalse(different.getDifferences().isEmpty());
        assertDecimal("-0.01", different.getDifferences().getFirst().getDifference());
    }

    @Test void columnSemanticsAndUnitsAreCheckedIndependentlyOfValues() {
        EvaluationReferenceContract expected = contract(
                "SELECT SUM(amount) AS paidAmount FROM order_events",
                "[]",
                "[{\"name\":\"paidAmount\",\"type\":\"NEWDECIMAL\",\"unit\":\"CNY\"}]",
                "[[\"1095.00\"]]", false);
        EvaluationComparisonResult wrongUnit = comparison.compare(expected,
                actual(List.of(column("value", "DECIMAL", "件")), List.of(List.of(new BigDecimal("1095.00")))));
        assertFalse(wrongUnit.getColumnsMatch());
        assertTrue(wrongUnit.getRowsMatch());
        assertFalse(wrongUnit.getResultMatch());
        assertTrue(wrongUnit.getDifferences().stream().anyMatch(d -> "UNIT".equals(d.getKind())));

        EvaluationComparisonResult wrongType = comparison.compare(expected,
                actual(List.of(column("value", "VARCHAR", "CNY")), List.of(List.of("1095.00"))));
        assertFalse(wrongType.getColumnsMatch());
        assertTrue(wrongType.getDifferences().stream().anyMatch(d -> "COLUMN_TYPE".equals(d.getKind())));

        EvaluationComparisonResult wrongCount = comparison.compare(expected,
                actual(List.of(column("a", "DECIMAL", "CNY"), column("b", "DECIMAL", "CNY")),
                        List.of(List.of(new BigDecimal("1095.00"), BigDecimal.ONE))));
        assertFalse(wrongCount.getColumnsMatch());
        assertTrue(wrongCount.getDifferences().stream().anyMatch(d -> "COLUMN_COUNT".equals(d.getKind())));
    }

    @Test void nullZeroEmptyStringAndEmptyResultAreDistinct() {
        EvaluationReferenceContract nullRow = contract(
                "SELECT MAX(value) AS value FROM metrics", "[]",
                "[{\"name\":\"value\",\"type\":\"NEWDECIMAL\",\"unit\":\"CNY\"}]", "[[null]]", false);
        assertTrue(comparison.compare(nullRow,
                actual(List.of(column("value", "DECIMAL", "CNY")), List.of(single(null)))).getResultMatch());
        assertFalse(comparison.compare(nullRow,
                actual(List.of(column("value", "DECIMAL", "CNY")), List.of(single(BigDecimal.ZERO)))).getResultMatch());

        EvaluationReferenceContract zeroRow = contract(
                "SELECT COALESCE(SUM(value),0) AS value FROM metrics", "[]",
                "[{\"name\":\"value\",\"type\":\"NEWDECIMAL\",\"unit\":\"CNY\"}]", "[[\"0.00\"]]", false);
        assertTrue(comparison.compare(zeroRow,
                actual(List.of(column("value", "DECIMAL", "CNY")), List.of(single(BigDecimal.ZERO)))).getResultMatch());
        assertFalse(comparison.compare(zeroRow,
                actual(List.of(column("value", "DECIMAL", "CNY")), List.of(single(null)))).getResultMatch());

        EvaluationReferenceContract empty = contract(
                "SELECT value FROM metrics WHERE 1 = 0", "[]",
                "[{\"name\":\"value\",\"type\":\"NEWDECIMAL\",\"unit\":\"CNY\"}]", "[]", false);
        assertTrue(comparison.compare(empty,
                actual(List.of(column("value", "DECIMAL", "CNY")), List.of())).getResultMatch());
        assertFalse(comparison.compare(empty,
                actual(List.of(column("value", "DECIMAL", "CNY")), List.of(single(BigDecimal.ZERO)))).getResultMatch());

        EvaluationReferenceContract string = contract(
                "SELECT name AS name FROM products", "[]",
                "[{\"name\":\"name\",\"type\":\"VAR_STRING\",\"unit\":null}]", "[[\"\"]]", false);
        assertTrue(comparison.compare(string,
                actual(List.of(column("name", "VARCHAR", null)), List.of(single("")))).getResultMatch());
        assertFalse(comparison.compare(string,
                actual(List.of(column("name", "VARCHAR", null)), List.of(single(null)))).getResultMatch());
    }

    @Test void unorderedComparisonKeepsDuplicateRowMultiplicity() {
        EvaluationReferenceContract expected = contract(
                "SELECT value AS value FROM metrics", "[]",
                "[{\"name\":\"value\",\"type\":\"LONGLONG\",\"unit\":null}]", "[[1],[1],[2]]", false);
        List<SqlColumn> columns = List.of(column("value", "BIGINT", null));
        assertTrue(comparison.compare(expected,
                actual(columns, List.of(single(2), single(1), single(1)))).getResultMatch());
        EvaluationComparisonResult missingDuplicate = comparison.compare(expected,
                actual(columns, List.of(single(2), single(1))));
        assertFalse(missingDuplicate.getResultMatch());
        assertTrue(missingDuplicate.getDifferences().stream().anyMatch(d -> "MISSING_ROW".equals(d.getKind())));
        EvaluationComparisonResult extra = comparison.compare(expected,
                actual(columns, List.of(single(1), single(1), single(2), single(2))));
        assertFalse(extra.getResultMatch());
        assertTrue(extra.getDifferences().stream().anyMatch(d -> "EXTRA_ROW".equals(d.getKind())));
    }

    @Test void orderedComparisonHonoursDeclaredOrderAndTieColumns() {
        EvaluationReferenceContract tiedWithoutTieBreak = contract(
                "SELECT dimension, quantity FROM order_items ORDER BY quantity DESC", "[]",
                "[{\"name\":\"dimension\",\"type\":\"LONGLONG\",\"unit\":null},"
                        + "{\"name\":\"quantity\",\"type\":\"LONGLONG\",\"unit\":null}]",
                "[[1,5],[2,5]]", true);
        List<SqlColumn> columns = List.of(column("dimension", "BIGINT", null), column("quantity", "BIGINT", null));
        assertTrue(comparison.compare(tiedWithoutTieBreak,
                actual(columns, List.of(List.of(2, 5), List.of(1, 5)))).getResultMatch());

        EvaluationReferenceContract tiedWithTieBreak = contract(
                "SELECT dimension, quantity FROM order_items ORDER BY quantity DESC, dimension ASC", "[]",
                "[{\"name\":\"dimension\",\"type\":\"LONGLONG\",\"unit\":null},"
                        + "{\"name\":\"quantity\",\"type\":\"LONGLONG\",\"unit\":null}]",
                "[[1,5],[2,5]]", true);
        EvaluationComparisonResult swapped = comparison.compare(tiedWithTieBreak,
                actual(columns, List.of(List.of(2, 5), List.of(1, 5))));
        assertFalse(swapped.getOrderMatch());
        assertFalse(swapped.getResultMatch());
        assertTrue(swapped.getFailureCodes().contains("ORDER"));
        assertTrue(comparison.compare(tiedWithTieBreak,
                actual(columns, List.of(List.of(1, 5), List.of(2, 5)))).getResultMatch());
    }

    @Test void truncatedResultNeverMatches() {
        EvaluationReferenceContract expected = contract(
                "SELECT id AS id FROM products ORDER BY id", "[]",
                "[{\"name\":\"id\",\"type\":\"LONGLONG\",\"unit\":null}]", "[[1]]", true);
        EvaluationComparisonResult result = comparison.compare(expected,
                actual(List.of(column("id", "BIGINT", null)), List.of(single(1)), true));
        assertTrue(result.getRowsMatch());
        assertFalse(result.getResultMatch());
        assertTrue(result.getFailureCodes().contains("TRUNCATED"));
        assertFalse(result.getEndToEndPass());
    }

    @Test void sameAmountWithWrongConditionShowsMatchingValueButFailsEndToEnd() {
        EvaluationReferenceContract expected = contract(
                "SELECT SUM(amount) AS value FROM order_events e WHERE e.event_type = ? AND e.category_id = ?",
                "[{\"type\":\"STRING\",\"value\":\"PAYMENT\"},{\"type\":\"LONG\",\"value\":\"1\"}]",
                "[{\"name\":\"value\",\"type\":\"NEWDECIMAL\",\"unit\":\"CNY\"}]", "[[\"1095.00\"]]", false);
        SqlResult actual = actual(List.of(column("value", "DECIMAL", "CNY")),
                List.of(List.of(new BigDecimal("1095.00"))));
        EvaluationComparisonResult result = comparison.compare(expected, actual,
                "SELECT SUM(amount) AS value FROM order_events o WHERE o.event_type = ?", List.of("PAYMENT"));
        assertTrue(result.getResultMatch());
        assertTrue(result.getColumnsMatch());
        assertEquals(Boolean.FALSE, result.getConditionsMatch());
        assertFalse(result.getEndToEndPass());
        assertTrue(result.getFailureCodes().contains("CONDITIONS"));
        assertTrue(result.getDifferences().stream().anyMatch(d -> "CONDITIONS".equals(d.getKind())
                && d.getDetail() != null && d.getDetail().contains("条件")));
    }

    @Test void conditionComparisonNormalizesAliasesPredicateOrderAndBoundValues() {
        EvaluationReferenceContract expected = contract(
                "SELECT SUM(amount) AS value FROM q_order_events e WHERE e.event_type = ? AND e.occurred_at >= ?",
                "[{\"type\":\"STRING\",\"value\":\"PAYMENT\"},{\"type\":\"INSTANT\",\"value\":\"2026-12-06T16:00:00Z\"}]",
                "[{\"name\":\"value\",\"type\":\"NEWDECIMAL\",\"unit\":\"CNY\"}]", "[[\"318.00\"]]", false);
        SqlResult actual = actual(List.of(column("value", "DECIMAL", "CNY")),
                List.of(List.of(new BigDecimal("318.00"))));
        EvaluationComparisonResult result = comparison.compare(expected, actual,
                "SELECT SUM(amount) AS value FROM order_events o WHERE o.occurred_at >= ? AND o.event_type = ?",
                new ArrayList<>(List.of("2026-12-06T16:00:00Z", "PAYMENT")));
        assertEquals(Boolean.TRUE, result.getConditionsMatch());
        assertTrue(result.getEndToEndPass());

        EvaluationComparisonResult extra = comparison.compare(expected, actual,
                "SELECT SUM(amount) AS value FROM order_events o WHERE o.event_type = ? AND o.occurred_at >= ? AND o.category_id = ?",
                List.of("PAYMENT", "2026-12-06T16:00:00Z", 1L));
        assertEquals(Boolean.FALSE, extra.getConditionsMatch());
        assertFalse(extra.getEndToEndPass());
    }

    @Test void timeStringsAreComparedAsUtcInstants() {
        EvaluationReferenceContract expected = contract(
                "SELECT MAX(occurred_at) AS latest FROM order_events", "[]",
                "[{\"name\":\"latest\",\"type\":\"DATETIME\",\"unit\":null}]",
                "[[\"2026-12-12T04:00:00Z\"]]", false);
        EvaluationComparisonResult result = comparison.compare(expected,
                actual(List.of(column("latest", "DATETIME", null)),
                        List.of(single("2026-12-12 04:00:00"))));
        assertTrue(result.getResultMatch());
    }

    @Test void missingActualResultIsNotTreatedAsMatch() {
        EvaluationReferenceContract expected = contract(
                "SELECT id AS id FROM products", "[]",
                "[{\"name\":\"id\",\"type\":\"LONGLONG\",\"unit\":null}]", "[[1]]", false);
        EvaluationComparisonResult result = comparison.compare(expected, null);
        assertFalse(result.getResultMatch());
        assertFalse(result.getEndToEndPass());
        assertTrue(result.getFailureCodes().contains("MISSING_RESULT"));
    }

    @Test void fixedLedgerContractFromRepositoryAssetCompares1095Precisely() throws Exception {
        tools.jackson.databind.JsonNode asset = json.readTree(
                java.nio.file.Files.readString(java.nio.file.Path.of("../evaluation/reference-results.json")));
        tools.jackson.databind.JsonNode reference = asset.at("/contracts/J01/1");
        String definition = """
                {"sql":"SELECT COALESCE(SUM(i.unit_price*i.quantity),0) AS paidAmount FROM order_events e JOIN orders o ON o.id=e.order_id JOIN order_items i ON i.order_id=o.id WHERE e.event_type=? AND e.occurred_at>=? AND e.occurred_at<?",
                 "parameters":[{"type":"STRING","value":"PAYMENT"},{"type":"INSTANT","value":"2026-11-30T16:00:00Z"},{"type":"INSTANT","value":"2026-12-12T04:00:00Z"}],
                 "columns":%s,"rows":%s,"ordered":%s,"scale":2,"roundingMode":"HALF_UP"}
                """.formatted(reference.get("columns"), reference.get("rows"),
                reference.get("ordered").asBoolean());
        EvaluationReferenceContract contract = EvaluationReferenceContract.from(json.readTree(definition));
        assertEquals("1095.00", contract.getRows().getFirst().getFirst().toString());
        EvaluationComparisonResult result = comparison.compare(contract,
                actual(List.of(column("paidAmount", "NEWDECIMAL", "元")),
                        List.of(List.of(new BigDecimal("1095")))));
        assertTrue(result.getResultMatch());
        assertTrue(result.getEndToEndPass());
    }

    private List<Object> single(Object value) {
        List<Object> row = new ArrayList<>();
        row.add(value);
        return row;
    }
}
