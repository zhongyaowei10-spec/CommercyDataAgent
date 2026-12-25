package com.commerce.dataagent.integration.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.encoder.EncoderBase;
import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.domain.rule.observability.ObservabilityFields;
import com.commerce.dataagent.domain.rule.observability.ObservabilityProjection;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import tools.jackson.databind.json.JsonMapper;

/**
 * Logback 单行 JSON 编码器：所有框架与第三方日志都经白名单投影，不输出任意正文。
 *
 * <p>结构化运行日志直接以安全 JSON 进入；其余日志只保留静态事件名与关联字段。
 * 编码或写入失败时仅输出受限降级事件与一次控制台信号，不递归调用日志框架。
 */
public class StructuredLogEncoder extends EncoderBase<ILoggingEvent> {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SERVICE = "commerce-dataagent";
    private static final String ENVIRONMENT = "runtime";
    private static final AtomicBoolean CONSOLE_DEGRADED = new AtomicBoolean(false);

    private final ObservabilityLogEncoder encoder = new ObservabilityLogEncoder();

    @Override
    public byte[] headerBytes() {
        return null;
    }

    @Override
    public byte[] footerBytes() {
        return null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public byte[] encode(ILoggingEvent input) {
        try {
            String line = normalize(input);
            return (line + "\n").getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException failure) {
            return degraded();
        }
    }

    private String normalize(ILoggingEvent input) {
        Map<String, Object> fields = new LinkedHashMap<>();
        String message = input.getFormattedMessage();
        if (message != null && message.startsWith("{")) {
            try {
                Map<String, Object> parsed = JSON.readValue(message, Map.class);
                Map<String, Object> projected = ObservabilityProjection.projectLogEvent(parsed);
                fields.putAll(projected);
            } catch (ObservabilityProjection.RedactionFailure rejected) {
                signalDegradation();
                return encoder.degradation(rejected.code(),
                        input.getLevel() == null ? "INFO" : input.getLevel().toString());
            } catch (RuntimeException rejected) {
                fields.put("event", "app.event");
            }
        } else {
            fields.put("event", message != null && ObservationIdRules.validId(message.trim())
                    ? message.trim() : "app.log");
        }
        fields.put("timestamp", Instant.now().toString());
        fields.put("service", SERVICE);
        fields.put("environment", ENVIRONMENT);
        fields.put("level", input.getLevel() == null ? "INFO" : input.getLevel().toString());
        fields.put("outcome", fields.getOrDefault("outcome", "LOGGED"));
        ch.qos.logback.classic.spi.IThrowableProxy throwable = input.getThrowableProxy();
        if (throwable != null) {
            String className = throwable.getClassName();
            if (ObservationIdRules.validId(className)) {
                fields.put("errorType", className);
            }
            ch.qos.logback.classic.spi.StackTraceElementProxy[] frames =
                    throwable.getStackTraceElementProxyArray();
            if (frames != null) {
                for (ch.qos.logback.classic.spi.StackTraceElementProxy frame : frames) {
                    StackTraceElement element = frame.getStackTraceElement();
                    if (element != null && element.getClassName().startsWith("com.commerce.dataagent")
                            && element.getLineNumber() > 0 && ObservationIdRules.validId(element.getMethodName())) {
                        fields.put("stackFrames", List.of(Map.of(
                                "method", element.getMethodName(), "line", element.getLineNumber())));
                        break;
                    }
                }
            }
        }

        Map<String, String> mdc = input.getMDCPropertyMap();
        if (mdc != null) {
            addIfValid(fields, ObservationContext.MDC_REQUEST_ID, mdc.get(ObservationContext.MDC_REQUEST_ID));
            addIfValid(fields, ObservationContext.MDC_TRACE_ID, mdc.get(ObservationContext.MDC_TRACE_ID));
            addIfValid(fields, ObservationContext.MDC_SPAN_ID, mdc.get(ObservationContext.MDC_SPAN_ID));
            for (String key : ObservabilityFields.BUSINESS_ID_FIELDS) {
                addIfValid(fields, key, mdc.get(key));
            }
        }
        String line = encoder.encode(fields);
        if (line.contains("observability.redaction_failed")) {
            signalDegradation();
        }
        return line;
    }

    private static void signalDegradation() {
        if (CONSOLE_DEGRADED.compareAndSet(false, true)) {
            // 有限控制台降级信号，不含原始内容，也不通过日志框架递归。
            System.err.println("observability.log_degraded outcome=REJECTED");
        }
    }

    private static void addIfValid(Map<String, Object> target, String key, String value) {
        if (ObservationIdRules.validId(value)) {
            target.putIfAbsent(key, value);
        }
    }

    private static byte[] degraded() {
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("timestamp", Instant.now().toString());
        fallback.put("service", SERVICE);
        fallback.put("environment", ENVIRONMENT);
        fallback.put("level", "ERROR");
        fallback.put("event", "observability.redaction_failed");
        fallback.put("outcome", "REJECTED");
        fallback.put("errorCode", "ENCODING_FAILED");
        return (JSON.writeValueAsString(fallback) + "\n").getBytes(StandardCharsets.UTF_8);
    }
}
