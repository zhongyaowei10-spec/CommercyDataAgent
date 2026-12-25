package com.commerce.dataagent.domain.rule.customer;

import com.commerce.dataagent.exception.CustomerFailure;
import java.util.regex.Pattern;

/** 顾客地址簿输入规则：收货人、电话、详细地址与数量上限。 */
public final class CustomerAddressRules {

    /** 每位顾客最多保存的地址条数。 */
    public static final int MAX_ADDRESSES = 20;

    public static final int MAX_RECIPIENT_LENGTH = 100;
    public static final int MAX_PHONE_LENGTH = 32;
    public static final int MAX_STREET_LENGTH = 255;

    private static final Pattern PHONE_CHARACTERS = Pattern.compile("^[0-9+()\\-\\s]+$");
    private static final int MIN_PHONE_DIGITS = 5;
    private static final int MAX_PHONE_DIGITS = 20;

    private CustomerAddressRules() {
    }

    public static String requireRecipient(String raw) {
        return requireText(raw, MAX_RECIPIENT_LENGTH, "收货人");
    }

    public static String requireStreet(String raw) {
        return requireText(raw, MAX_STREET_LENGTH, "详细地址");
    }

    /** 电话允许数字及常见拨号分隔符，并要求有效数字位数，避免保存无法拨打的号码。 */
    public static String requirePhone(String raw) {
        String phone = requireText(raw, MAX_PHONE_LENGTH, "联系电话");
        int digitCount = digits(phone);
        if (!phoneCharactersAllowed(phone) || digitCount < MIN_PHONE_DIGITS || digitCount > MAX_PHONE_DIGITS) {
            throw invalid("请填写有效的联系电话。");
        }
        return phone;
    }

    private static String requireText(String raw, int maxLength, String label) {
        if (raw == null || raw.isBlank()) {
            throw invalid("请填写" + label + "。");
        }
        String trimmed = raw.strip();
        if (trimmed.length() > maxLength) {
            throw invalid(label + "最多 " + maxLength + " 个字符。");
        }
        return trimmed;
    }

    static int digits(String value) {
        int count = 0;
        for (int index = 0; index < value.length(); index++) {
            if (Character.isDigit(value.charAt(index))) {
                count++;
            }
        }
        return count;
    }

    static boolean phoneCharactersAllowed(String value) {
        return PHONE_CHARACTERS.matcher(value).matches();
    }

    static CustomerFailure invalid(String detail) {
        return CustomerFailure.invalid(detail);
    }
}
