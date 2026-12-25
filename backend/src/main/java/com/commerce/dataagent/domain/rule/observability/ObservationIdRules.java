package com.commerce.dataagent.domain.rule.observability;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 观测标识与 W3C traceparent 的严格校验规则。
 *
 * <p>只接受固定字母数字与有限标点，拒绝换行、控制字符、空白与超长值；
 * 外部 traceparent 仅在版本 00 且 traceId/spanId 非零时有效。
 */
public final class ObservationIdRules {

    public static final int MAX_ID_LENGTH = 100;
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.-]{0,99}$");
    private static final Pattern HEX32 = Pattern.compile("^[0-9a-f]{32}$");
    private static final Pattern HEX16 = Pattern.compile("^[0-9a-f]{16}$");
    private static final Pattern TRACEPARENT = Pattern.compile("^00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private ObservationIdRules() {
    }

    public record Traceparent(String traceId, String parentSpanId, String traceFlags) {
    }

    public static boolean validId(String value) {
        return value != null && ID.matcher(value).matches();
    }

    public static boolean validTraceId(String value) {
        return value != null && HEX32.matcher(value).matches() && !"00000000000000000000000000000000".equals(value);
    }

    public static boolean validSpanId(String value) {
        return value != null && HEX16.matcher(value).matches() && !"0000000000000000".equals(value);
    }

    public static Traceparent parseTraceparent(String value) {
        if (value == null || value.length() > 64) {
            return null;
        }
        Matcher matcher = TRACEPARENT.matcher(value.trim());
        if (!matcher.matches()) {
            return null;
        }
        String traceId = matcher.group(1);
        String parentSpanId = matcher.group(2);
        if ("00000000000000000000000000000000".equals(traceId)
                || "0000000000000000".equals(parentSpanId)) {
            return null;
        }
        return new Traceparent(traceId, parentSpanId, matcher.group(3));
    }

    public static String formatTraceparent(String traceId, String spanId, String traceFlags) {
        if (!validTraceId(traceId) || !validSpanId(spanId) || traceFlags == null
                || !TRACEPARENT.matcher("00-" + traceId + "-" + spanId + "-" + traceFlags.toLowerCase(Locale.ROOT)).matches()) {
            return null;
        }
        return "00-" + traceId + "-" + spanId + "-" + traceFlags.toLowerCase(Locale.ROOT);
    }

    public static String newRequestId() {
        return randomHex(16);
    }

    public static String newTraceId() {
        return randomHex(16);
    }

    public static String newSpanId() {
        return randomHex(8);
    }

    private static String randomHex(int bytes) {
        byte[] raw = new byte[bytes];
        RANDOM.nextBytes(raw);
        char[] chars = new char[bytes * 2];
        for (int i = 0; i < bytes; i++) {
            int unsigned = raw[i] & 0xff;
            chars[i * 2] = HEX[unsigned >>> 4];
            chars[i * 2 + 1] = HEX[unsigned & 0x0f];
        }
        return new String(chars);
    }
}
