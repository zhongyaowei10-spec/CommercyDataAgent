package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceColumn;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceContract;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import com.commerce.dataagent.domain.dto.sql.SqlColumn;
import com.commerce.dataagent.domain.dto.sql.SqlResult;
import com.commerce.dataagent.domain.entity.evaluation.EvaluationCase;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationReferencePolicy;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationResultComparison;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationRunRules;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationComparisonResult;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationReferenceResult;
import com.commerce.dataagent.mapper.evaluation.EvaluationReferenceSql;
import java.math.BigDecimal;
import java.sql.SQLTimeoutException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 通过服务端已登记基线的只读 MyBatis 会话执行审核后的参考查询。
 *
 * <p>参考查询与 Agent SQL 访问同一隔离事实快照，执行前后核对冻结基线与配置；参考自身验证失败、
 * 超时或结果与审核标准不一致均返回基线 ERROR，不伪装成 Agent 错误。网页只能选择服务端配置的
 * 基线标识，不能传入 JDBC 地址，也不通过 Docker 命令访问数据库；Worker 不接收数据库凭据。
 */
@Service
public class EvaluationReferenceService {
    private final EvaluationBaselineRegistryService registry;
    private final EvaluationResultComparison comparison = new EvaluationResultComparison();
    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    public EvaluationReferenceService(EvaluationBaselineRegistryService registry) {
        this.registry = registry;
    }

    public EvaluationReferenceResult execute(EvaluationRunContext context, EvaluationCase sample) {
        if (context == null || sample == null || sample.getDefinitionJson() == null) {
            return EvaluationReferenceResult.failure("REFERENCE_INVALID");
        }
        JsonNode definition;
        try {
            definition = json.readTree(sample.getDefinitionJson());
        } catch (RuntimeException invalid) {
            return EvaluationReferenceResult.failure("REFERENCE_INVALID");
        }
        return execute(context, definition);
    }

    public EvaluationReferenceResult execute(EvaluationRunContext context, JsonNode definition) {
        try {
            EvaluationRunRules runRules = new EvaluationRunRules();
            runRules.validate(context);
        } catch (RuntimeException invalid) {
            return EvaluationReferenceResult.failure("BASELINE_CONFIG_INVALID");
        }
        try {
            if (definition == null || !definition.isObject()) {
                return EvaluationReferenceResult.failure("REFERENCE_INVALID");
            }
            if (!baselineMatches(context, definition)) {
                return EvaluationReferenceResult.failure("BASELINE_MISMATCH");
            }
            if (!context.getRuleVersion().equals(definition.path("knowledgeVersion").asText())
                    || (definition.has("schemaVersion")
                    && !context.getSchemaVersion().equals(definition.get("schemaVersion").asText()))) {
                return EvaluationReferenceResult.failure("BASELINE_MISMATCH");
            }
            EvaluationReferenceContract contract;
            try {
                contract = EvaluationReferenceContract.from(definition.get("reference"));
            } catch (RuntimeException invalid) {
                return EvaluationReferenceResult.failure("REFERENCE_INVALID");
            }
            try {
                new EvaluationReferencePolicy().validate(contract.getSql(), contract.getParameters());
                EvaluationReferenceSql.bounded(contract.getSql(), contract.getParameters());
            } catch (RuntimeException rejected) {
                return EvaluationReferenceResult.failure("REFERENCE_REJECTED");
            }
            try {
                registry.verify(context);
            } catch (RuntimeException changed) {
                return EvaluationReferenceResult.failure("BASELINE_MISMATCH");
            }
            EvaluationRuntimeService runtime;
            try {
                runtime = registry.runtime(context.getBaselineId());
            } catch (RuntimeException unavailable) {
                return EvaluationReferenceResult.failure("BASELINE_UNAVAILABLE");
            }
            List<Map<String, Object>> rawRows;
            try {
                runtime.validateReference(contract.getSql(),contract.getParameters(),context.getRuleVersion());
                rawRows = runtime.referenceQuery(contract.getSql(), contract.getParameters());
            } catch (RuntimeException failure) {
                if (isTimeout(failure)) {
                    return EvaluationReferenceResult.failure("REFERENCE_TIMEOUT");
                }
                return EvaluationReferenceResult.failure("REFERENCE_EXECUTION_FAILED");
            }
            if (rawRows == null) {
                return EvaluationReferenceResult.failure("REFERENCE_EXECUTION_FAILED");
            }
            if (rawRows.size() > EvaluationReferenceSql.MAX_ROWS) {
                return EvaluationReferenceResult.failure("REFERENCE_ROW_LIMIT");
            }
            List<List<Object>> rows;
            try {
                rows = mapRows(contract, rawRows);
            } catch (ReferenceMappingException invalid) {
                return EvaluationReferenceResult.failure(invalid.code);
            }
            try {
                registry.verify(context);
            } catch (RuntimeException changed) {
                return EvaluationReferenceResult.failure("BASELINE_MISMATCH");
            }
            // 执行结果须与审核时冻结的标准一致；数据或参考 SQL 漂移时属于基线 ERROR。
            List<SqlColumn> columns = new ArrayList<>();
            for (EvaluationReferenceColumn column : contract.getColumns()) {
                columns.add(new SqlColumn(column.getName(), column.getType(), column.getUnit()));
            }
            SqlResult executed = new SqlResult(columns, rows, false, Instant.EPOCH, 0);
            EvaluationComparisonResult snapshot = comparison.compare(contract, executed);
            if (!snapshot.getResultMatch()) {
                return EvaluationReferenceResult.failure("REFERENCE_SNAPSHOT_MISMATCH");
            }
            return EvaluationReferenceResult.success(contract.getColumns(), rows);
        } catch (RuntimeException unexpected) {
            return EvaluationReferenceResult.failure("REFERENCE_EXECUTION_FAILED");
        }
    }

    private boolean baselineMatches(EvaluationRunContext context, JsonNode definition) {
        if ((definition.has("dialect") && !context.getDialect().equals(definition.path("dialect").asText()))
                || (definition.has("seedVersion") && !context.getSeedVersion().equals(definition.path("seedVersion").asText()))) {
            return false;
        }
        JsonNode baseline = definition.get("baseline");
        if (baseline == null || !baseline.isObject()) {
            return false;
        }
        if (!context.getBaselineId().equals(baseline.path("id").asText())
                || !context.getBaselineHash().equals(baseline.path("hash").asText())
                || !context.getTimeZone().equals(baseline.path("timeZone").asText())) {
            return false;
        }
        try {
            return context.getAsOf().equals(Instant.parse(baseline.path("asOf").asText()));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private List<List<Object>> mapRows(EvaluationReferenceContract contract, List<Map<String, Object>> rawRows) {
        List<List<Object>> rows = new ArrayList<>();
        if (rawRows.isEmpty()) {
            return rows;
        }
        int width = contract.getColumns().size();
        for (Map<String, Object> raw : rawRows) {
            if (raw == null || raw.size() != width) {
                throw new ReferenceMappingException("REFERENCE_COLUMNS_MISMATCH");
            }
            Map<String, Object> lookup = new HashMap<>();
            for (Map.Entry<String, Object> entry : raw.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().toLowerCase(Locale.ROOT);
                if (lookup.put(key, entry.getValue()) != null) {
                    throw new ReferenceMappingException("REFERENCE_COLUMNS_MISMATCH");
                }
            }
            List<Object> row = new ArrayList<>();
            for (EvaluationReferenceColumn column : contract.getColumns()) {
                String key = column.getName().toLowerCase(Locale.ROOT);
                if (!lookup.containsKey(key)) {
                    throw new ReferenceMappingException("REFERENCE_COLUMNS_MISMATCH");
                }
                row.add(scalar(lookup.get(key)));
            }
            rows.add(row);
        }
        return rows;
    }

    private Object scalar(Object value) {
        if (value == null || value instanceof String || value instanceof Boolean) {
            return value;
        }
        if (value instanceof BigDecimal || value instanceof java.math.BigInteger) {
            return value;
        }
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Float || value instanceof Double) {
            double number = ((Number) value).doubleValue();
            if (!Double.isFinite(number)) {
                throw new ReferenceMappingException("REFERENCE_UNSUPPORTED_VALUE");
            }
            return BigDecimal.valueOf(number);
        }
        if (value instanceof Instant instant) {
            return instant.toString();
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant().toString();
        }
        if (value instanceof LocalDateTime local) {
            return local.toInstant(ZoneOffset.UTC).toString();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().toString();
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate().toString();
        }
        if (value instanceof LocalDate date) {
            return date.toString();
        }
        if (value instanceof java.sql.Time time) {
            return time.toLocalTime().toString();
        }
        if (value instanceof LocalTime time) {
            return time.toString();
        }
        if (value instanceof byte[] bytes) {
            return Base64.getEncoder().encodeToString(bytes);
        }
        throw new ReferenceMappingException("REFERENCE_UNSUPPORTED_VALUE");
    }

    private boolean isTimeout(Throwable failure) {
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth < 20) {
            if(current instanceof java.sql.SQLException sql && ("57014".equals(sql.getSQLState()) || "55P03".equals(sql.getSQLState()))) { return true; }
            if (current instanceof SQLTimeoutException) {
                return true;
            }
            String name = current.getClass().getSimpleName().toLowerCase(Locale.ROOT);
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase(Locale.ROOT);
            if (name.contains("timeout") || message.contains("timeout")
                    || message.contains("maximum execution time") || message.contains("statement cancelled")) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }

    private static final class ReferenceMappingException extends RuntimeException {
        private final String code;

        private ReferenceMappingException(String code) {
            super(code);
            this.code = code;
        }
    }
}
