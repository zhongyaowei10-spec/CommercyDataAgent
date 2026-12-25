package com.commerce.dataagent.integration.observability;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.domain.rule.observability.ObservabilityProjection;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;

/**
 * 单行安全 JSON 运行日志入口：统一字段、级别与安全异常摘要。
 *
 * <p>正常业务结果与冲突记 INFO，依赖失败/格式拒绝记 WARN，非预期异常记 ERROR；
 * 同一异常只在指定边界记录一次，其余层只传受控错误码。
 */
public final class StructuredRuntimeLogger {

    private static final String SERVICE = "commerce-dataagent";
    private static final String ENVIRONMENT = "runtime";

    private final Logger delegate;
    private final ObservabilityLogEncoder encoder;

    public StructuredRuntimeLogger(Logger delegate, ObservabilityLogEncoder encoder) {
        this.delegate = delegate;
        this.encoder = encoder;
    }

    public void info(String event, String outcome, long durationMs, Map<String, ?> extra) {
        emit("INFO", event, outcome, null, durationMs, null, extra);
    }

    public void warn(String event, String outcome, String errorCode, long durationMs, Map<String, ?> extra) {
        emit("WARN", event, outcome, errorCode, durationMs, null, extra);
    }

    public void error(String event, String errorCode, long durationMs, Throwable failure, Map<String, ?> extra) {
        emit("ERROR", event, "FAILED", errorCode, durationMs, failure, extra);
    }

    private void emit(String level, String event, String outcome, String errorCode,
            long durationMs, Throwable failure, Map<String, ?> extra) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("timestamp", Instant.now().toString());
        fields.put("service", SERVICE);
        fields.put("environment", ENVIRONMENT);
        fields.put("level", level);
        fields.put("event", ObservationIdRules.validId(event) ? event : "app.event");
        fields.put("outcome", ObservationIdRules.validId(outcome) ? outcome : "UNKNOWN");
        fields.put("durationMs", durationMs);
        if (ObservationIdRules.validId(errorCode)) {
            fields.put("errorCode", errorCode);
        }
        fields.putAll(encoder.currentCorrelationFields());
        if (failure != null) {
            fields.putAll(ObservabilityProjection.safeExceptionSummary(failure, "com.commerce.dataagent"));
        }
        if (extra != null) {
            for (Map.Entry<String, ?> entry : extra.entrySet()) {
                fields.putIfAbsent(entry.getKey(), entry.getValue());
            }
        }
        String line;
        try {
            ObservabilityProjection.projectLogEvent(fields);
            line = encoder.encode(fields);
        } catch (ObservabilityProjection.RedactionFailure rejected) {
            line = encoder.degradation(rejected.code(), level);
        }
        switch (level) {
            case "WARN" -> delegate.warn(line);
            case "ERROR" -> delegate.error(line);
            default -> delegate.info(line);
        }
    }
}
