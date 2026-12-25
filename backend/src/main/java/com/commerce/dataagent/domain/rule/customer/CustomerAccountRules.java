package com.commerce.dataagent.domain.rule.customer;

import com.commerce.dataagent.exception.CustomerFailure;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** 顾客账号输入规则：注册用户名、密码与昵称的统一校验。 */
public final class CustomerAccountRules {

    /** 用户名只允许 ASCII 字母、数字、下划线与连字符，长度 3–32。 */
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_-]{3,32}$");

    /** 密码按字符计 8–64；编码后字节上限取 bcrypt 的 72 字节，避免哈希实现静默截断。 */
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_LENGTH = 64;
    public static final int MAX_PASSWORD_BYTES = 72;

    public static final int MAX_NICKNAME_LENGTH = 50;

    private CustomerAccountRules() {
    }

    /** 校验并返回注册用户名；不做大小写规范化，唯一性由 LOWER(username) 唯一索引保证。 */
    public static String requireUsername(String raw) {
        if (raw == null || !USERNAME.matcher(raw).matches()) {
            throw invalid("用户名须为 3–32 位字母、数字、下划线或连字符。");
        }
        return raw;
    }

    /** 校验并返回密码原文，密码不进入响应、日志或审计。 */
    public static String requirePassword(String raw, String label) {
        if (raw == null || raw.isBlank()
                || raw.length() < MIN_PASSWORD_LENGTH || raw.length() > MAX_PASSWORD_LENGTH) {
            throw invalid(label + "长度须为 8–64 个字符。");
        }
        if (passwordBytes(raw) > MAX_PASSWORD_BYTES) {
            throw invalid(label + "过长，请减少字符后重试。");
        }
        return raw;
    }

    /** 昵称为空等价于清空；超长直接拒绝，不静默截断。 */
    public static String normalizeNickname(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_NICKNAME_LENGTH) {
            throw invalid("昵称最多 50 个字符。");
        }
        return trimmed;
    }

    static boolean usernameMatches(String value) {
        return USERNAME.matcher(value).matches();
    }

    static int passwordBytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    static CustomerFailure invalid(String detail) {
        return CustomerFailure.invalid(detail);
    }
}
