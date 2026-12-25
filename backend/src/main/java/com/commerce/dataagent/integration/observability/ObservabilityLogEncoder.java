package com.commerce.dataagent.integration.observability;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.domain.rule.observability.ObservabilityFields;
import com.commerce.dataagent.domain.rule.observability.ObservabilityProjection;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

/**
 * 单行 JSON 运行日志编码器：白名单投影 → 序列化 → 体积复核，失败时只输出受限降级事件。
 *
 * <p>编码过程不输出原始字段、异常正文或请求/响应内容，也不递归调用日志框架。
 */
public final class ObservabilityLogEncoder {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public String encode(Map<String, ?> fields) {
        String encoded;
        try {
            Map<String, Object> safe = ObservabilityProjection.projectLogEvent(fields);
            encoded = JSON.writeValueAsString(safe);
            if (encoded.getBytes(StandardCharsets.UTF_8).length > ObservabilityFields.MAX_EVENT_BYTES
                    || encoded.indexOf('\n') >= 0 || encoded.indexOf('\r') >= 0) {
                return degradation("EVENT_TOO_LARGE");
            }
            return encoded;
        } catch (ObservabilityProjection.RedactionFailure failure) {
            return degradation(failure.code());
        } catch (RuntimeException failure) {
            return degradation("ENCODING_FAILED");
        }
    }

    /** 从当前 MDC 仅提取受控关联字段，不输出其他 MDC 键。 */
    public Map<String, String> currentCorrelationFields() {
        Map<String, String> fields = new LinkedHashMap<>();
        putIfValid(fields, ObservationContext.MDC_REQUEST_ID, MDC.get(ObservationContext.MDC_REQUEST_ID));
        putIfValid(fields, ObservationContext.MDC_TRACE_ID, MDC.get(ObservationContext.MDC_TRACE_ID));
        putIfValid(fields, ObservationContext.MDC_SPAN_ID, MDC.get(ObservationContext.MDC_SPAN_ID));
        for (String key : ObservabilityFields.BUSINESS_ID_FIELDS) {
            putIfValid(fields, key, MDC.get(key));
        }
        return fields;
    }

    private static void putIfValid(Map<String, String> target, String key, String value) {
        if (ObservationIdRules.validId(value)) {
            target.put(key, value);
        }
    }

    /** 脱敏失败时唯一允许输出的受限降级事件，不含任何原始字段。 */
    public String degradation(String code) {
        return degradation(code, "ERROR");
    }

    public String degradation(String code, String level) {
        String safeCode = ObservationIdRules.validId(code) ? code : "REDACTION_FAILED";
        String safeLevel = ObservationIdRules.validId(level) ? level : "ERROR";
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("timestamp", Instant.now().toString());
        fallback.put("service", "commerce-dataagent");
        fallback.put("environment", "runtime");
        fallback.put("level", safeLevel);
        fallback.put("event", "observability.redaction_failed");
        fallback.put("outcome", "REJECTED");
        fallback.put("errorCode", safeCode);
        return JSON.writeValueAsString(fallback);
    }
}
