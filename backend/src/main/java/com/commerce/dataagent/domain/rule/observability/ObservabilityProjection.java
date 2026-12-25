package com.commerce.dataagent.domain.rule.observability;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 日志与 span 元数据的显式白名单投影、安全异常摘要与出口过滤。
 *
 * <p>任何未批准字段、控制字符、超限字符串或不可序列化对象均触发 {@link RedactionFailure}，
 * 调用方必须丢弃相应观测并输出受限降级信号，绝不旁路写原始内容。
 */
public final class ObservabilityProjection {

    private ObservabilityProjection() {
    }

    public static final class RedactionFailure extends RuntimeException {
        private final String code;

        public RedactionFailure(String code) {
            super(code);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    /** 生成仅含白名单字段的日志事件映射；调用方再编码为单行 JSON。 */
    public static Map<String, Object> projectLogEvent(Map<String, ?> fields) {
        Map<String, Object> safe = new LinkedHashMap<>();
        if (fields == null) {
            return safe;
        }
        for (Map.Entry<String, ?> entry : fields.entrySet()) {
            String key = entry.getKey();
            if (!ObservabilityFields.LOG_FIELD_WHITELIST.contains(key)) {
                throw new RedactionFailure("FIELD_NOT_ALLOWED");
            }
            Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (value instanceof Boolean || value instanceof Integer || value instanceof Long) {
                safe.put(key, value);
            } else if (value instanceof Double number) {
                if (!number.isNaN() && !number.isInfinite()) {
                    safe.put(key, number);
                } else {
                    throw new RedactionFailure("INVALID_NUMBER");
                }
            } else if (value instanceof Float number) {
                if (!number.isNaN() && !number.isInfinite()) {
                    safe.put(key, number.doubleValue());
                } else {
                    throw new RedactionFailure("INVALID_NUMBER");
                }
            } else if (value instanceof String text) {
                safe.put(key, safeString(key, text));
            } else if ("stackFrames".equals(key) && value instanceof List<?> frames) {
                safe.put(key, safeFrames(frames));
            } else {
                throw new RedactionFailure("UNSUPPORTED_VALUE");
            }
        }
        return safe;
    }

    /** OTLP 出口过滤：仅放行白名单属性，自动框架事件中的 URL/header/SQL/正文一律剔除。 */
    public static Map<String, Object> filterExportAttributes(Map<String, ?> attributes) {
        Map<String, Object> safe = new LinkedHashMap<>();
        if (attributes == null) {
            return safe;
        }
        for (Map.Entry<String, ?> entry : attributes.entrySet()) {
            String key = entry.getKey();
            if (!ObservabilityFields.isAllowedExportAttribute(key)) {
                continue;
            }
            Object value = entry.getValue();
            try {
                if (value instanceof Boolean || value instanceof Integer || value instanceof Long) {
                    safe.put(key, value);
                } else if (value instanceof Double number && !number.isNaN() && !number.isInfinite()) {
                    safe.put(key, number);
                } else if (value instanceof String text) {
                    safe.put(key, safeString(key, text));
                }
            } catch (RedactionFailure rejected) {
                // 单个属性脱敏失败时丢弃该属性，不阻断其余元数据导出，也不写原值。
            }
        }
        return safe;
    }

    /** 只保留异常类型与指定应用包内的类名/方法/行号，不读取异常消息或 cause 正文。 */
    public static Map<String, Object> safeExceptionSummary(Throwable error, String applicationPackage) {
        Map<String, Object> summary = new LinkedHashMap<>();
        String type = error == null ? "Exception" : error.getClass().getSimpleName();
        summary.put("errorType", ObservationIdRules.validId(type) ? type : "Exception");
        List<Map<String, Object>> frames = new ArrayList<>();
        if (error != null && applicationPackage != null && !applicationPackage.isBlank()) {
            for (StackTraceElement element : error.getStackTrace()) {
                String className = element.getClassName();
                if (className == null || !className.startsWith(applicationPackage)) {
                    continue;
                }
                String method = element.getMethodName();
                int line = element.getLineNumber();
                if (!ObservationIdRules.validId(method) || line < 1 || line > 1_000_000) {
                    continue;
                }
                Map<String, Object> frame = new LinkedHashMap<>();
                frame.put("method", method);
                frame.put("line", line);
                frames.add(frame);
                if (frames.size() >= ObservabilityFields.MAX_STACK_FRAMES) {
                    break;
                }
            }
        }
        summary.put("stackFrames", frames);
        return summary;
    }

    private static String safeString(String field, String value) {
        if (value.getBytes(StandardCharsets.UTF_8).length > ObservabilityFields.MAX_EVENT_BYTES) {
            throw new RedactionFailure("EVENT_TOO_LARGE");
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch == 0x7f) {
                throw new RedactionFailure("CONTROL_CHARACTER");
            }
        }
        if ("message".equals(field) && value.length() > ObservabilityFields.MAX_MESSAGE_LENGTH) {
            throw new RedactionFailure("MESSAGE_TOO_LARGE");
        }
        return value;
    }

    private static List<Map<String, Object>> safeFrames(List<?> frames) {
        if (frames.size() > ObservabilityFields.MAX_STACK_FRAMES) {
            throw new RedactionFailure("INVALID_STACK_FRAME");
        }
        List<Map<String, Object>> safe = new ArrayList<>();
        for (Object item : frames) {
            if (!(item instanceof Map<?, ?> frame) || frame.size() != 2) {
                throw new RedactionFailure("INVALID_STACK_FRAME");
            }
            Object method = frame.get("method");
            Object line = frame.get("line");
            if (!(method instanceof String text) || !ObservationIdRules.validId(text)
                    || !(line instanceof Integer number) || number < 1 || number > 1_000_000) {
                throw new RedactionFailure("INVALID_STACK_FRAME");
            }
            Map<String, Object> copy = new LinkedHashMap<>();
            copy.put("method", text);
            copy.put("line", number);
            safe.add(copy);
        }
        return safe;
    }
}
