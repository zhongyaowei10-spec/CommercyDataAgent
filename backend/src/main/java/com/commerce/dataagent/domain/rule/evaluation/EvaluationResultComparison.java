package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceColumn;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceContract;
import com.commerce.dataagent.domain.dto.sql.SqlColumn;
import com.commerce.dataagent.domain.dto.sql.SqlResult;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationComparisonResult;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationResultDifference;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.sf.jsqlparser.expression.BinaryExpression;
import net.sf.jsqlparser.expression.CaseExpression;
import net.sf.jsqlparser.expression.CastExpression;
import net.sf.jsqlparser.expression.DoubleValue;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.Function;
import net.sf.jsqlparser.expression.JdbcParameter;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.expression.NotExpression;
import net.sf.jsqlparser.expression.NullValue;
import net.sf.jsqlparser.expression.Parenthesis;
import net.sf.jsqlparser.expression.SignedExpression;
import net.sf.jsqlparser.expression.StringValue;
import net.sf.jsqlparser.expression.WhenClause;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.conditional.OrExpression;
import net.sf.jsqlparser.expression.operators.relational.Between;
import net.sf.jsqlparser.expression.operators.relational.ExistsExpression;
import net.sf.jsqlparser.expression.operators.relational.ExpressionList;
import net.sf.jsqlparser.expression.operators.relational.InExpression;
import net.sf.jsqlparser.expression.operators.relational.IsNullExpression;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.FromItem;
import net.sf.jsqlparser.statement.select.Join;
import net.sf.jsqlparser.statement.select.OrderByElement;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SelectItem;
import net.sf.jsqlparser.statement.select.SetOperationList;
import net.sf.jsqlparser.statement.select.WithItem;

/**
 * 经营结果与审核参考契约的比较规则。
 *
 * <p>列按顺序以类型族和已知单位映射；数值使用 BigDecimal 并按审核精度与舍入规则比较；
 * 无序结果按保留重复次数的多重集比较；有序结果从参考 SQL 的 ORDER BY 解析并列键，
 * 同键组内允许并列交换；NULL、零、空字符串与空结果集互不混淆；截断一律判失败。
 * 条件差异由参考 SQL 与实际 SQL 的 WHERE/HAVING 谓词（结合绑定参数）归一化比较得出。
 */
public final class EvaluationResultComparison {
    private static final int MAX_DIFFERENCES = 20;
    private static final Pattern NUMERIC = Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");
    private static final Pattern TIME_PREFIX = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}[T ]");
    private static final Pattern PARAMETER_TOKEN = Pattern.compile("^__EVAL_PARAM_(\\d+)__$");
    private static final Set<String> NUMBER_TYPES = Set.of(
            "NEWDECIMAL", "DECIMAL", "NUMERIC", "TINY", "SHORT", "LONG", "LONGLONG", "INT24", "TINYINT",
            "SMALLINT", "INT", "INTEGER", "MEDIUMINT", "BIGINT", "FLOAT", "DOUBLE", "BIT", "BOOLEAN", "INT2", "INT4", "INT8", "FLOAT4", "FLOAT8", "BOOL");
    private static final Set<String> STRING_TYPES = Set.of("VAR_STRING", "STRING", "VARCHAR", "CHAR", "ENUM", "SET", "BLOB", "TEXT");

    public EvaluationComparisonResult compare(EvaluationReferenceContract expected, SqlResult actual) {
        return compare(expected, actual, null, null);
    }

    public EvaluationComparisonResult compare(EvaluationReferenceContract expected, SqlResult actual,
            String actualSql, List<Object> actualParameters) {
        if (expected == null || expected.getSql() == null || expected.getColumns() == null
                || expected.getColumns().isEmpty() || expected.getRows() == null) {
            throw new IllegalArgumentException("参考契约不完整。");
        }
        RoundingMode rounding;
        try {
            rounding = RoundingMode.valueOf(expected.getRoundingMode());
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("舍入规则无效。");
        }
        EvaluationComparisonResult result = new EvaluationComparisonResult();
        result.setExpectedRowCount(expected.getRows().size());
        if (actual == null) {
            result.setActualRowCount(0);
            addFailure(result, "MISSING_RESULT");
            addDifference(result, new EvaluationResultDifference("MISSING_RESULT", null, null, null, null, null, "缺少实际查询结果。"));
            result.setResultMatch(false);
            result.setConditionsMatch(null);
            result.setEndToEndPass(false);
            return result;
        }
        List<SqlColumn> actualColumns = actual.columns() == null ? List.of() : actual.columns();
        List<List<Object>> actualRows = actual.rows() == null ? List.of() : actual.rows();
        result.setActualRowCount(actualRows.size());
        result.setTruncated(actual.truncated());
        result.setColumnsMatch(compareColumns(expected.getColumns(), actualColumns, result));
        result.setOrderMatch(true);

        int width = expected.getColumns().size();
        List<List<Object>> normalizedExpectedRaw = new ArrayList<>();
        for (List<Object> row : expected.getRows()) {
            if (row == null || row.size() != width) {
                throw new IllegalArgumentException("参考结果行与列数不一致。");
            }
            normalizedExpectedRaw.add(new ArrayList<>(row));
        }
        boolean shapeMismatch = false;
        List<List<Object>> usableActualRows = new ArrayList<>();
        for (int index = 0; index < actualRows.size(); index++) {
            List<Object> row = actualRows.get(index);
            if (row == null || row.size() != width) {
                shapeMismatch = true;
                addFailure(result, "ROW_WIDTH");
                addDifference(result, new EvaluationResultDifference("ROW_WIDTH", index, null, String.valueOf(width),
                        row == null ? "null" : String.valueOf(row.size()), null, "实际结果行列数与标准不一致。"));
            } else {
                usableActualRows.add(row);
            }
        }

        List<List<NormalizedValue>> expectedRows = normalizeRows(normalizedExpectedRaw, expected.getScale(), rounding);
        if (shapeMismatch) {
            result.setRowsMatch(false);
            result.setOrderMatch(false);
            addFailure(result, "ROWS");
        } else {
            List<List<NormalizedValue>> normalizedActualRows = normalizeRows(usableActualRows, expected.getScale(), rounding);
            compareRows(expected, normalizedExpectedRaw, usableActualRows, expectedRows, normalizedActualRows, result);
        }
        if (actual.truncated()) {
            addFailure(result, "TRUNCATED");
            addDifference(result, new EvaluationResultDifference("TRUNCATED", null, null, "false", "true", null, "结果被截断，不能判为正确。"));
        }
        result.setResultMatch(result.getColumnsMatch() && result.getRowsMatch() && result.getOrderMatch() && !result.getTruncated());
        Boolean conditions = compareConditions(expected, actualSql, actualParameters, result);
        result.setConditionsMatch(conditions);
        result.setEndToEndPass(result.getResultMatch() && !Boolean.FALSE.equals(conditions));
        return result;
    }

    private boolean compareColumns(List<EvaluationReferenceColumn> expected, List<SqlColumn> actual,
            EvaluationComparisonResult result) {
        if (expected.size() != actual.size()) {
            addFailure(result, "COLUMNS");
            addDifference(result, new EvaluationResultDifference("COLUMN_COUNT", null, null,
                    String.valueOf(expected.size()), String.valueOf(actual.size()), null, "结果列数不一致。"));
            return false;
        }
        boolean matched = true;
        for (int index = 0; index < expected.size(); index++) {
            EvaluationReferenceColumn expectedColumn = expected.get(index);
            SqlColumn actualColumn = actual.get(index);
            if (actualColumn == null) {
                matched = false;
                addFailure(result, "COLUMNS");
                addDifference(result, new EvaluationResultDifference("COLUMN_MISSING", null, index,
                        expectedColumn.getName(), "null", null, "缺少结果列。"));
                continue;
            }
            String expectedFamily = typeFamily(expectedColumn.getType());
            String actualFamily = typeFamily(actualColumn.type());
            if (!expectedFamily.equals(actualFamily)) {
                matched = false;
                addFailure(result, "COLUMNS");
                addDifference(result, new EvaluationResultDifference("COLUMN_TYPE", null, index,
                        expectedColumn.getName() + ":" + expectedFamily,
                        actualColumn.name() + ":" + actualFamily, null, "结果列类型语义不一致。"));
            }
            String expectedUnit = normalizeUnit(expectedColumn.getUnit());
            if (expectedUnit != null && !expectedUnit.equals(normalizeUnit(actualColumn.unit()))) {
                matched = false;
                addFailure(result, "COLUMNS");
                addDifference(result, new EvaluationResultDifference("UNIT", null, index,
                        expectedUnit, normalizeUnit(actualColumn.unit()), null, "结果列单位不一致。"));
            }
        }
        return matched;
    }

    private void compareRows(EvaluationReferenceContract expected, List<List<Object>> expectedRaw,
            List<List<Object>> actualRaw, List<List<NormalizedValue>> expectedRows,
            List<List<NormalizedValue>> actualRows, EvaluationComparisonResult result) {
        if (!expected.getOrdered()) {
            boolean matched = compareUnordered(expectedRaw, actualRaw, expectedRows, actualRows, result);
            result.setRowsMatch(matched);
            result.setOrderMatch(true);
            if (!matched) {
                addFailure(result, "ROWS");
            }
            return;
        }
        int[] orderColumns = resolveOrderColumns(expected.getSql(), expected.getColumns());
        if (orderColumns == null) {
            compareStrictOrder(expectedRaw, actualRaw, expectedRows, actualRows, result);
            return;
        }
        boolean orderMatched = compareOrderKeys(expectedRaw, actualRaw, expectedRows, actualRows, orderColumns, result);
        result.setOrderMatch(orderMatched);
        boolean rowsMatched = false;
        if (orderMatched) {
            rowsMatched = compareOrderedGroups(expectedRaw, actualRaw, expectedRows, actualRows, orderColumns, result);
        }
        result.setRowsMatch(orderMatched && rowsMatched);
        if (!orderMatched) {
            addFailure(result, "ORDER");
            addFailure(result, "ROWS");
        } else if (!rowsMatched) {
            addFailure(result, "ROWS");
        }
    }

    private boolean compareUnordered(List<List<Object>> expectedRaw, List<List<Object>> actualRaw,
            List<List<NormalizedValue>> expected, List<List<NormalizedValue>> actual,
            EvaluationComparisonResult result) {
        Map<List<String>, Integer> expectedCounts = counts(expected);
        Map<List<String>, Integer> actualCounts = counts(actual);
        if (expectedCounts.equals(actualCounts)) {
            return true;
        }
        Map<List<String>, Integer> remainingActual = new HashMap<>(actualCounts);
        List<Integer> missingExpected = new ArrayList<>();
        for (int index = 0; index < expected.size(); index++) {
            List<String> key = keys(expected.get(index));
            int count = remainingActual.getOrDefault(key, 0);
            if (count > 0) {
                remainingActual.put(key, count - 1);
            } else {
                missingExpected.add(index);
            }
        }
        Map<List<String>, Integer> remainingExpected = new HashMap<>(expectedCounts);
        List<Integer> extraActual = new ArrayList<>();
        for (int index = 0; index < actual.size(); index++) {
            List<String> key = keys(actual.get(index));
            int count = remainingExpected.getOrDefault(key, 0);
            if (count > 0) {
                remainingExpected.put(key, count - 1);
            } else {
                extraActual.add(index);
            }
        }
        int paired = Math.min(missingExpected.size(), extraActual.size());
        for (int i = 0; i < paired; i++) {
            int expectedIndex = missingExpected.get(i);
            int actualIndex = extraActual.get(i);
            addRowDifference(expected, actual, expectedRaw, actualRaw, expectedIndex, actualIndex, "VALUE", result);
        }
        for (int i = paired; i < missingExpected.size(); i++) {
            int expectedIndex = missingExpected.get(i);
            addDifference(result, new EvaluationResultDifference("MISSING_ROW", expectedIndex, null,
                    renderRow(expectedRaw.get(expectedIndex)), null, null, "标准结果行在实际结果中缺失（含重复次数）。"));
        }
        for (int i = paired; i < extraActual.size(); i++) {
            int actualIndex = extraActual.get(i);
            addDifference(result, new EvaluationResultDifference("EXTRA_ROW", actualIndex, null, null,
                    renderRow(actualRaw.get(actualIndex)), null, "实际结果存在标准之外的行。"));
        }
        return false;
    }

    private void compareStrictOrder(List<List<Object>> expectedRaw, List<List<Object>> actualRaw,
            List<List<NormalizedValue>> expected, List<List<NormalizedValue>> actual,
            EvaluationComparisonResult result) {
        int common = Math.min(expected.size(), actual.size());
        boolean matched = expected.size() == actual.size();
        result.setOrderMatch(matched);
        for (int index = 0; index < common; index++) {
            if (!keys(expected.get(index)).equals(keys(actual.get(index)))) {
                matched = false;
                result.setOrderMatch(false);
                addRowDifference(expected, actual, expectedRaw, actualRaw, index, index, "ORDER", result);
            }
        }
        for (int index = common; index < expected.size(); index++) {
            matched = false;
            result.setOrderMatch(false);
            addDifference(result, new EvaluationResultDifference("MISSING_ROW", index, null,
                    renderRow(expectedRaw.get(index)), null, null, "实际结果缺少有序行。"));
        }
        for (int index = common; index < actual.size(); index++) {
            matched = false;
            result.setOrderMatch(false);
            addDifference(result, new EvaluationResultDifference("EXTRA_ROW", index, null, null,
                    renderRow(actualRaw.get(index)), null, "实际结果存在多余有序行。"));
        }
        result.setRowsMatch(matched);
        if (!matched) {
            addFailure(result, "ORDER");
            addFailure(result, "ROWS");
        }
    }

    private boolean compareOrderKeys(List<List<Object>> expectedRaw, List<List<Object>> actualRaw,
            List<List<NormalizedValue>> expected, List<List<NormalizedValue>> actual, int[] orderColumns,
            EvaluationComparisonResult result) {
        if (expected.size() != actual.size()) {
            addFailure(result, "ORDER");
            addDifference(result, new EvaluationResultDifference("ORDER", null, null,
                    String.valueOf(expected.size()), String.valueOf(actual.size()), null, "有序结果行数不一致。"));
            return false;
        }
        boolean matched = true;
        for (int index = 0; index < expected.size(); index++) {
            if (!sortKeys(expected.get(index), orderColumns).equals(sortKeys(actual.get(index), orderColumns))) {
                matched = false;
                addDifference(result, new EvaluationResultDifference("ORDER", index, null,
                        renderRow(expectedRaw.get(index)), renderRow(actualRaw.get(index)), null, "排序或并列规则要求的位置不一致。"));
                break;
            }
        }
        return matched;
    }

    private boolean compareOrderedGroups(List<List<Object>> expectedRaw, List<List<Object>> actualRaw,
            List<List<NormalizedValue>> expected, List<List<NormalizedValue>> actual, int[] orderColumns,
            EvaluationComparisonResult result) {
        int start = 0;
        boolean matched = true;
        while (start < expected.size()) {
            List<String> key = sortKeys(expected.get(start), orderColumns);
            int end = start + 1;
            while (end < expected.size() && sortKeys(expected.get(end), orderColumns).equals(key)) {
                end++;
            }
            Map<List<String>, Integer> expectedCounts = new HashMap<>();
            Map<List<String>, Integer> actualCounts = new HashMap<>();
            for (int index = start; index < end; index++) {
                expectedCounts.merge(keys(expected.get(index)), 1, Integer::sum);
                actualCounts.merge(keys(actual.get(index)), 1, Integer::sum);
            }
            if (!expectedCounts.equals(actualCounts)) {
                matched = false;
                for (int index = start; index < end; index++) {
                    List<String> rowKey = keys(expected.get(index));
                    if (!Objects.equals(expectedCounts.get(rowKey), actualCounts.get(rowKey))) {
                        addRowDifference(expected, actual, expectedRaw, actualRaw, index, index, "ORDER", result);
                        break;
                    }
                }
            }
            start = end;
        }
        return matched;
    }

    private int[] resolveOrderColumns(String sql, List<EvaluationReferenceColumn> columns) {
        if (sql == null || sql.isBlank()) {
            return null;
        }
        try {
            Statement statement = CCJSqlParserUtil.parse(sql, parser -> parser.withTimeOut(1000));
            if (!(statement instanceof Select select)) {
                return null;
            }
            Select current = select;
            while (current instanceof ParenthesedSelect nested) {
                current = nested.getSelect();
            }
            if (!(current instanceof PlainSelect plain) || plain.getOrderByElements() == null
                    || plain.getOrderByElements().isEmpty()) {
                return null;
            }
            Map<String, Integer> names = new HashMap<>();
            for (int index = 0; index < plain.getSelectItems().size(); index++) {
                SelectItem<?> item = plain.getSelectItems().get(index);
                if (item.getAlias() != null && item.getAlias().getName() != null) {
                    names.putIfAbsent(cleanIdentifier(item.getAlias().getName()), index);
                }
                Expression expression = item.getExpression();
                if (expression instanceof Column column) {
                    names.putIfAbsent(cleanIdentifier(column.getColumnName()), index);
                }
                names.putIfAbsent(normalizeExpressionText(expression), index);
            }
            int[] resolved = new int[plain.getOrderByElements().size()];
            for (int index = 0; index < plain.getOrderByElements().size(); index++) {
                OrderByElement element = plain.getOrderByElements().get(index);
                Expression expression = element.getExpression();
                Integer column = null;
                if (expression instanceof Column value) {
                    column = names.get(cleanIdentifier(value.getColumnName()));
                } else if (expression instanceof LongValue value) {
                    long ordinal = value.getValue();
                    if (ordinal >= 1 && ordinal <= plain.getSelectItems().size()) {
                        column = (int) ordinal - 1;
                    }
                } else {
                    column = names.get(normalizeExpressionText(expression));
                }
                if (column == null) {
                    return null;
                }
                resolved[index] = column;
            }
            return resolved;
        } catch (Exception invalid) {
            return null;
        }
    }

    private void addRowDifference(List<List<NormalizedValue>> expected, List<List<NormalizedValue>> actual,
            List<List<Object>> expectedRaw, List<List<Object>> actualRaw, int expectedIndex, int actualIndex,
            String kind, EvaluationComparisonResult result) {
        int column = 0;
        int width = expected.get(expectedIndex).size();
        for (int index = 0; index < width; index++) {
            if (!expected.get(expectedIndex).get(index).key().equals(actual.get(actualIndex).get(index).key())) {
                column = index;
                break;
            }
        }
        NormalizedValue expectedValue = expected.get(expectedIndex).get(column);
        NormalizedValue actualValue = actual.get(actualIndex).get(column);
        BigDecimal difference = null;
        if ("NUMBER".equals(expectedValue.kind()) && "NUMBER".equals(actualValue.kind())) {
            difference = actualValue.number().subtract(expectedValue.number());
        }
        addDifference(result, new EvaluationResultDifference(kind, expectedIndex, column,
                cellText(expectedRaw.get(expectedIndex).get(column)), cellText(actualRaw.get(actualIndex).get(column)),
                difference, "结果值不一致。"));
    }

    private List<List<NormalizedValue>> normalizeRows(List<List<Object>> rows, int scale, RoundingMode rounding) {
        List<List<NormalizedValue>> result = new ArrayList<>();
        for (List<Object> row : rows) {
            List<NormalizedValue> values = new ArrayList<>();
            for (Object cell : row) {
                values.add(normalizeValue(cell, scale, rounding));
            }
            result.add(values);
        }
        return result;
    }

    private NormalizedValue normalizeValue(Object raw, int scale, RoundingMode rounding) {
        if (raw == null) {
            return new NormalizedValue("NULL", null, null);
        }
        if (raw instanceof Boolean value) {
            return number(new BigDecimal(value ? 1 : 0), scale, rounding);
        }
        if (raw instanceof Number value) {
            try {
                BigDecimal decimal;
                if (value instanceof BigDecimal already) {
                    decimal = already;
                } else if (value instanceof java.math.BigInteger big) {
                    decimal = new BigDecimal(big);
                } else if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
                    decimal = BigDecimal.valueOf(value.longValue());
                } else {
                    double number = value.doubleValue();
                    if (!Double.isFinite(number)) {
                        return new NormalizedValue("STRING", null, String.valueOf(value));
                    }
                    decimal = BigDecimal.valueOf(number);
                }
                return number(decimal, scale, rounding);
            } catch (NumberFormatException invalid) {
                return new NormalizedValue("STRING", null, String.valueOf(value));
            }
        }
        if (raw instanceof Instant value) {
            return new NormalizedValue("TIME", null, value.toString());
        }
        if (raw instanceof OffsetDateTime value) {
            return new NormalizedValue("TIME", null, value.toInstant().toString());
        }
        if (raw instanceof LocalDateTime value) {
            return new NormalizedValue("TIME", null, value.toInstant(ZoneOffset.UTC).toString());
        }
        if (raw instanceof Timestamp value) {
            return new NormalizedValue("TIME", null, value.toInstant().toString());
        }
        if (raw instanceof java.sql.Date value) {
            return new NormalizedValue("STRING", null, value.toLocalDate().toString());
        }
        if (raw instanceof LocalDate value) {
            return new NormalizedValue("STRING", null, value.toString());
        }
        if (raw instanceof LocalTime value) {
            return new NormalizedValue("STRING", null, value.toString());
        }
        if (raw instanceof java.sql.Time value) {
            return new NormalizedValue("STRING", null, value.toLocalTime().toString());
        }
        String text = String.valueOf(raw);
        if (NUMERIC.matcher(text).matches()) {
            try {
                return number(new BigDecimal(text), scale, rounding);
            } catch (NumberFormatException ignored) {
                // 回落为字符串值。
            }
        }
        if (TIME_PREFIX.matcher(text).find()) {
            String time = normalizeTime(text);
            if (time != null) {
                return new NormalizedValue("TIME", null, time);
            }
        }
        return new NormalizedValue("STRING", null, text);
    }

    private NormalizedValue number(BigDecimal value, int scale, RoundingMode rounding) {
        BigDecimal rounded = value.setScale(scale, rounding);
        return new NormalizedValue("NUMBER", rounded, null);
    }

    private String normalizeTime(String text) {
        String candidate = text.replace(' ', 'T');
        try {
            if (candidate.endsWith("Z") || hasOffset(candidate)) {
                return OffsetDateTime.parse(candidate).toInstant().toString();
            }
            return LocalDateTime.parse(candidate).toInstant(ZoneOffset.UTC).toString();
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private boolean hasOffset(String text) {
        if (text.length() < 6) {
            return false;
        }
        char sign = text.charAt(text.length() - 6);
        char colon = text.charAt(text.length() - 3);
        return (sign == '+' || sign == '-') && colon == ':';
    }

    private Boolean compareConditions(EvaluationReferenceContract expected, String actualSql,
            List<Object> actualParameters, EvaluationComparisonResult result) {
        if (actualSql == null || actualSql.isBlank()) {
            return null;
        }
        try {
            RoundingMode rounding = RoundingMode.valueOf(expected.getRoundingMode());
            List<Object> actualValues = actualParameters == null ? List.of() : actualParameters;
            PredicateContext expectedContext = new PredicateContext(expected.getScale(), rounding)
                    .withParameters(expected.getParameters());
            PredicateContext actualContext = new PredicateContext(expected.getScale(), rounding)
                    .withParameters(actualValues);
            String expectedSql = bind(expected.getSql(), expected.getParameters());
            String actualBound = bind(actualSql, actualValues);
            List<String> expectedPredicates = predicates(expectedSql, expectedContext);
            List<String> actualPredicates = predicates(actualBound, actualContext);
            Map<String, Integer> expectedCounts = countPredicates(expectedPredicates);
            Map<String, Integer> actualCounts = countPredicates(actualPredicates);
            if (expectedCounts.equals(actualCounts)) {
                return true;
            }
            addFailure(result, "CONDITIONS");
            Map<String, Integer> remainingActual = new HashMap<>(actualCounts);
            for (Map.Entry<String, Integer> entry : expectedCounts.entrySet()) {
                int matched = Math.min(entry.getValue(), remainingActual.getOrDefault(entry.getKey(), 0));
                int missing = entry.getValue() - matched;
                if (matched > 0) {
                    remainingActual.put(entry.getKey(), remainingActual.get(entry.getKey()) - matched);
                }
                for (int index = 0; index < missing; index++) {
                    addDifference(result, new EvaluationResultDifference("CONDITIONS", null, null,
                            truncate(entry.getKey()), null, null, "实际 SQL 缺少或改写了必需条件。"));
                }
            }
            for (Map.Entry<String, Integer> entry : remainingActual.entrySet()) {
                for (int index = 0; index < entry.getValue(); index++) {
                    addDifference(result, new EvaluationResultDifference("CONDITIONS", null, null, null,
                            truncate(entry.getKey()), null, "实际 SQL 包含标准之外的条件。"));
                }
            }
            return false;
        } catch (Exception invalid) {
            addFailure(result, "CONDITIONS_UNVERIFIED");
            addDifference(result, new EvaluationResultDifference("CONDITIONS", null, null, null, null, null,
                    "SQL 条件无法解析或参数数量不匹配，不能判为通过。"));
            return false;
        }
    }

    private String bind(String sql, List<Object> parameters) {
        if (sql == null || sql.isBlank() || parameters == null) {
            throw new IllegalArgumentException("SQL 或参数为空。");
        }
        StringBuilder output = new StringBuilder(sql.length() + 32);
        int parameterIndex = 0;
        char quote = 0;
        for (int index = 0; index < sql.length(); index++) {
            char current = sql.charAt(index);
            if (quote != 0) {
                output.append(current);
                if (current == quote) {
                    if (index + 1 < sql.length() && sql.charAt(index + 1) == quote) {
                        output.append(quote);
                        index++;
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (current == '\'' || current == '"' || current == '`') {
                quote = current;
                output.append(current);
                continue;
            }
            if (current == '?') {
                if (parameterIndex >= parameters.size()) {
                    throw new IllegalArgumentException("SQL 占位符多于参数。");
                }
                output.append("'__EVAL_PARAM_").append(parameterIndex).append("__'");
                parameterIndex++;
                continue;
            }
            output.append(current);
        }
        if (quote != 0 || parameterIndex != parameters.size()) {
            throw new IllegalArgumentException("SQL 参数数量不匹配。");
        }
        return output.toString();
    }

    private List<String> predicates(String sql, PredicateContext context) throws Exception {
        Statement statement = CCJSqlParserUtil.parse(sql, parser -> parser.withTimeOut(1000));
        if (!(statement instanceof Select select)) {
            throw new IllegalArgumentException("条件比较仅支持单条查询。");
        }
        List<Expression> expressions = new ArrayList<>();
        collectPredicateExpressions(select, expressions);
        List<String> result = new ArrayList<>();
        for (Expression expression : expressions) {
            result.add(canonical(expression, context));
        }
        return result;
    }

    private void collectPredicateExpressions(Select select, List<Expression> out) {
        if (select == null) {
            return;
        }
        if (select.getWithItemsList() != null) {
            for (WithItem<?> with : select.getWithItemsList()) {
                if (with != null) {
                    collectPredicateExpressions(with.getSelect(), out);
                }
            }
        }
        if (select instanceof ParenthesedSelect nested) {
            collectPredicateExpressions(nested.getSelect(), out);
            return;
        }
        if (select instanceof SetOperationList union) {
            for (Select branch : union.getSelects()) {
                collectPredicateExpressions(branch, out);
            }
            return;
        }
        if (!(select instanceof PlainSelect plain)) {
            return;
        }
        collectFromItem(plain.getFromItem(), out);
        if (plain.getJoins() != null) {
            for (Join join : plain.getJoins()) {
                collectFromItem(join.getRightItem(), out);
            }
        }
        addCondition(plain.getWhere(), out);
        addCondition(plain.getHaving(), out);
        if (plain.getSelectItems() != null) {
            for (SelectItem<?> item : plain.getSelectItems()) {
                collectExpressionSelects(item.getExpression(), out);
            }
        }
        collectExpressionSelects(plain.getWhere(), out);
        collectExpressionSelects(plain.getHaving(), out);
    }

    private void collectFromItem(FromItem item, List<Expression> out) {
        if (item instanceof ParenthesedSelect nested) {
            collectPredicateExpressions(nested.getSelect(), out);
        } else if (item instanceof Select select) {
            collectPredicateExpressions(select, out);
        }
    }

    private void addCondition(Expression condition, List<Expression> out) {
        if (condition == null) {
            return;
        }
        List<Expression> flattened = new ArrayList<>();
        flattenAnd(condition, flattened);
        out.addAll(flattened);
    }

    private void flattenAnd(Expression expression, List<Expression> out) {
        if (expression == null) {
            return;
        }
        if (expression instanceof Parenthesis parenthesis) {
            flattenAnd(parenthesis.getExpression(), out);
            return;
        }
        if (expression instanceof AndExpression and) {
            flattenAnd(and.getLeftExpression(), out);
            flattenAnd(and.getRightExpression(), out);
            return;
        }
        out.add(expression);
    }

    private void collectExpressionSelects(Expression expression, List<Expression> out) {
        if (expression == null) {
            return;
        }
        if (expression instanceof Select select) {
            collectPredicateExpressions(select, out);
            return;
        }
        if (expression instanceof Parenthesis parenthesis) {
            collectExpressionSelects(parenthesis.getExpression(), out);
        } else if (expression instanceof BinaryExpression binary) {
            collectExpressionSelects(binary.getLeftExpression(), out);
            collectExpressionSelects(binary.getRightExpression(), out);
        } else if (expression instanceof InExpression in) {
            collectExpressionSelects(in.getLeftExpression(), out);
            collectExpressionSelects(in.getRightExpression(), out);
        } else if (expression instanceof Function function && function.getParameters() != null) {
            for (Object argument : function.getParameters()) {
                if (argument instanceof Expression value) {
                    collectExpressionSelects(value, out);
                }
            }
        } else if (expression instanceof ExpressionList<?> list) {
            for (Object item : list) {
                if (item instanceof Expression value) {
                    collectExpressionSelects(value, out);
                }
            }
        }
    }

    private String canonical(Expression expression, PredicateContext context) {
        if (expression == null) {
            return "null";
        }
        if (expression instanceof Parenthesis parenthesis) {
            return canonical(parenthesis.getExpression(), context);
        }
        if (expression instanceof AndExpression and) {
            return "(" + canonical(and.getLeftExpression(), context) + " and " + canonical(and.getRightExpression(), context) + ")";
        }
        if (expression instanceof OrExpression or) {
            return "(" + canonical(or.getLeftExpression(), context) + " or " + canonical(or.getRightExpression(), context) + ")";
        }
        if (expression instanceof Column column) {
            return "c:" + cleanIdentifier(column.getColumnName());
        }
        if (expression instanceof LongValue value) {
            return "n:" + canonicalNumber(new BigDecimal(value.getValue()), context);
        }
        if (expression instanceof DoubleValue value) {
            return "n:" + canonicalNumber(BigDecimal.valueOf(value.getValue()), context);
        }
        if (expression instanceof StringValue value) {
            Matcher matcher = PARAMETER_TOKEN.matcher(value.getValue());
            if (matcher.matches()) {
                int index = Integer.parseInt(matcher.group(1));
                if (index < 0 || index >= context.parameters().size()) {
                    throw new IllegalArgumentException("参数索引越界。");
                }
                return context.parameters().get(index);
            }
            return "s:" + value.getValue();
        }
        if (expression instanceof NullValue) {
            return "null";
        }
        if (expression instanceof JdbcParameter) {
            return "?";
        }
        if (expression instanceof SignedExpression signed) {
            return "sign(" + signed.getSign() + "," + canonical(signed.getExpression(), context) + ")";
        }
        if (expression instanceof NotExpression not) {
            return "not(" + canonical(not.getExpression(), context) + ")";
        }
        if (expression instanceof ExistsExpression exists) {
            return (exists.isNot() ? "not " : "") + "exists("
                    + canonicalSubquery(exists.getRightExpression(), context) + ")";
        }
        if (expression instanceof Select select) {
            return "subquery(" + canonicalSubquery(select, context) + ")";
        }
        if (expression instanceof IsNullExpression isNull) {
            return canonical(isNull.getLeftExpression(), context) + (isNull.isNot() ? " is not null" : " is null");
        }
        if (expression instanceof InExpression in) {
            return canonical(in.getLeftExpression(), context) + (in.isNot() ? " not in " : " in ")
                    + canonical(in.getRightExpression(), context);
        }
        if (expression instanceof Between between) {
            return canonical(between.getLeftExpression(), context) + " between "
                    + canonical(between.getBetweenExpressionStart(), context) + " and "
                    + canonical(between.getBetweenExpressionEnd(), context);
        }
        if (expression instanceof BinaryExpression binary) {
            String operator = binary.getStringExpression() == null
                    ? binary.getClass().getSimpleName().toLowerCase(Locale.ROOT)
                    : binary.getStringExpression().toLowerCase(Locale.ROOT);
            return "(" + canonical(binary.getLeftExpression(), context) + " " + operator + " "
                    + canonical(binary.getRightExpression(), context) + ")";
        }
        if (expression instanceof Function function) {
            StringBuilder result = new StringBuilder(function.getName().toLowerCase(Locale.ROOT)).append('(');
            if (function.getParameters() != null) {
                boolean first = true;
                for (Object argument : function.getParameters()) {
                    if (!first) {
                        result.append(',');
                    }
                    first = false;
                    if (argument instanceof Expression value) {
                        result.append(canonical(value, context));
                    } else if (argument instanceof net.sf.jsqlparser.statement.select.AllColumns) {
                        result.append('*');
                    } else {
                        result.append(String.valueOf(argument).toLowerCase(Locale.ROOT));
                    }
                }
            }
            return result.append(')').toString();
        }
        if (expression instanceof ExpressionList<?> list) {
            StringBuilder result = new StringBuilder("(");
            boolean first = true;
            for (Object item : list) {
                if (!first) {
                    result.append(',');
                }
                first = false;
                if (item instanceof Expression value) {
                    result.append(canonical(value, context));
                } else {
                    result.append(String.valueOf(item));
                }
            }
            return result.append(')').toString();
        }
        if (expression instanceof CastExpression cast) {
            return "cast(" + canonical(cast.getLeftExpression(), context) + " as "
                    + cast.getColDataType().toString().toLowerCase(Locale.ROOT) + ")";
        }
        if (expression instanceof CaseExpression caseExpression) {
            StringBuilder result = new StringBuilder("case(");
            result.append(canonical(caseExpression.getSwitchExpression(), context));
            if (caseExpression.getWhenClauses() != null) {
                for (Object raw : caseExpression.getWhenClauses()) {
                    WhenClause when = (WhenClause) raw;
                    result.append(",when(").append(canonical(when.getWhenExpression(), context)).append(',')
                            .append(canonical(when.getThenExpression(), context)).append(')');
                }
            }
            result.append(",else(").append(canonical(caseExpression.getElseExpression(), context)).append("))");
            return result.toString();
        }
        return expression.getClass().getSimpleName().toLowerCase(Locale.ROOT) + ":"
                + normalizeExpressionText(expression);
    }

    private String canonicalSubquery(Expression expression, PredicateContext context) {
        if (!(expression instanceof Select select)) {
            return canonical(expression, context);
        }
        List<Expression> collected = new ArrayList<>();
        collectPredicateExpressions(select, collected);
        List<String> parts = new ArrayList<>();
        for (Expression item : collected) {
            parts.add(canonical(item, context));
        }
        java.util.Collections.sort(parts);
        return String.join("&", parts);
    }

    private String canonicalNumber(BigDecimal value, PredicateContext context) {
        BigDecimal rounded = value.setScale(context.scale(), context.rounding());
        if (rounded.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return rounded.stripTrailingZeros().toPlainString();
    }

    private String canonicalParameter(Object value, PredicateContext context) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Boolean bool) {
            return "n:" + canonicalNumber(new BigDecimal(bool ? 1 : 0), context);
        }
        if (value instanceof Number number) {
            BigDecimal decimal;
            if (number instanceof BigDecimal already) {
                decimal = already;
            } else if (number instanceof java.math.BigInteger big) {
                decimal = new BigDecimal(big);
            } else {
                decimal = BigDecimal.valueOf(number.doubleValue());
                if (number instanceof Byte || number instanceof Short || number instanceof Integer || number instanceof Long) {
                    decimal = BigDecimal.valueOf(number.longValue());
                }
            }
            return "n:" + canonicalNumber(decimal, context);
        }
        if (value instanceof Instant || value instanceof OffsetDateTime || value instanceof LocalDateTime
                || value instanceof Timestamp) {
            Object time = value;
            if (time instanceof Instant instant) {
                return "t:" + instant;
            }
            if (time instanceof OffsetDateTime offset) {
                return "t:" + offset.toInstant();
            }
            if (time instanceof LocalDateTime local) {
                return "t:" + local.toInstant(ZoneOffset.UTC);
            }
            return "t:" + ((Timestamp) time).toInstant();
        }
        String text = String.valueOf(value);
        if (NUMERIC.matcher(text).matches()) {
            try {
                return "n:" + canonicalNumber(new BigDecimal(text), context);
            } catch (NumberFormatException ignored) {
                // 回落为字符串。
            }
        }
        if (TIME_PREFIX.matcher(text).find()) {
            String time = normalizeTime(text);
            if (time != null) {
                return "t:" + time;
            }
        }
        return "s:" + text;
    }

    private Map<String, Integer> countPredicates(List<String> predicates) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String predicate : predicates) {
            counts.merge(predicate, 1, Integer::sum);
        }
        return counts;
    }

    private record PredicateContext(int scale, RoundingMode rounding, List<String> parameters) {
        PredicateContext(int scale, RoundingMode rounding) {
            this(scale, rounding, new ArrayList<>());
        }

        PredicateContext withParameters(List<Object> values) {
            List<String> formatted = new ArrayList<>();
            for (Object value : values) {
                formatted.add(canonicalParameterStatic(value, this));
            }
            return new PredicateContext(scale, rounding, formatted);
        }
    }

    private static String canonicalParameterStatic(Object value, PredicateContext context) {
        EvaluationResultComparison rules = new EvaluationResultComparison();
        return rules.canonicalParameter(value, context);
    }

    private String normalizeExpressionText(Expression expression) {
        return expression.toString().replace("`", "").replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private String typeFamily(String type) {
        if (type == null) {
            return "UNKNOWN";
        }
        String name = type.toUpperCase(Locale.ROOT).split("\\(", 2)[0].trim();
        if (name.isEmpty()) {
            return "UNKNOWN";
        }
        name = name.split("\\s+")[0];
        if (NUMBER_TYPES.contains(name)) {
            return "NUMBER";
        }
        if (STRING_TYPES.contains(name)) {
            return "STRING";
        }
        return name;
    }

    private String normalizeUnit(String unit) {
        if (unit == null || unit.isBlank()) {
            return null;
        }
        String value = unit.trim();
        return switch (value) {
            case "元", "人民币元" -> "CNY";
            case "笔" -> "单";
            default -> value;
        };
    }

    private String cleanIdentifier(String name) {
        if (name == null) {
            return "";
        }
        return name.replace("`", "").toLowerCase(Locale.ROOT);
    }

    private Map<List<String>, Integer> counts(List<List<NormalizedValue>> rows) {
        Map<List<String>, Integer> counts = new LinkedHashMap<>();
        for (List<NormalizedValue> row : rows) {
            counts.merge(keys(row), 1, Integer::sum);
        }
        return counts;
    }

    private List<String> keys(List<NormalizedValue> row) {
        List<String> result = new ArrayList<>();
        for (NormalizedValue value : row) {
            result.add(value.key());
        }
        return result;
    }

    private List<String> sortKeys(List<NormalizedValue> row, int[] orderColumns) {
        List<String> result = new ArrayList<>();
        for (int column : orderColumns) {
            if (column < 0 || column >= row.size()) {
                throw new IllegalStateException("排序键列索引越界。");
            }
            result.add(row.get(column).key());
        }
        return result;
    }

    private String cellText(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }
        return String.valueOf(value);
    }

    private String renderRow(List<Object> row) {
        StringBuilder text = new StringBuilder("[");
        boolean first = true;
        for (Object cell : row) {
            if (!first) {
                text.append(", ");
            }
            first = false;
            String value = cellText(cell);
            if (value.length() > 100) {
                value = value.substring(0, 100) + "...";
            }
            text.append(value);
        }
        return text.append(']').toString();
    }

    private String truncate(String value) {
        if (value == null || value.length() <= 300) {
            return value;
        }
        return value.substring(0, 300) + "...";
    }

    private void addFailure(EvaluationComparisonResult result, String code) {
        if (!result.getFailureCodes().contains(code)) {
            result.getFailureCodes().add(code);
        }
    }

    private void addDifference(EvaluationComparisonResult result, EvaluationResultDifference difference) {
        if (result.getDifferences().size() < MAX_DIFFERENCES) {
            result.getDifferences().add(difference);
        }
    }

    private record NormalizedValue(String kind, BigDecimal number, String text) {
        String key() {
            return switch (kind) {
                case "NULL" -> "null";
                case "NUMBER" -> "n:" + canonicalNumberValue(number);
                case "TIME" -> "t:" + text;
                default -> "s:" + text;
            };
        }

        private static String canonicalNumberValue(BigDecimal value) {
            BigDecimal rounded = value;
            if (rounded.compareTo(BigDecimal.ZERO) == 0) {
                return "0";
            }
            return rounded.stripTrailingZeros().toPlainString();
        }
    }
}
