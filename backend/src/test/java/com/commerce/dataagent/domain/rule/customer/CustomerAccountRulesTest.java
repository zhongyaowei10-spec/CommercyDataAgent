package com.commerce.dataagent.domain.rule.customer;

import com.commerce.dataagent.exception.CustomerFailure;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 注册与资料维护的输入规则，密码与昵称不进入任何响应。 */
class CustomerAccountRulesTest {

    @Test
    void usernameAcceptsAsciiLettersDigitsUnderscoreAndHyphenBetween3And32() {
        assertEquals("customer_01", CustomerAccountRules.requireUsername("customer_01"));
        assertEquals("a-b", CustomerAccountRules.requireUsername("a-b"));
        assertEquals("Ab9", CustomerAccountRules.requireUsername("Ab9"));
        assertEquals("a".repeat(32), CustomerAccountRules.requireUsername("a".repeat(32)));
    }

    @Test
    void usernameRejectsShortLongBlankAndNonAsciiValues() {
        for (String rejected : new String[] {null, "", "  ", "ab", "a".repeat(33), "customer a", "customer.a",
                "顾客账号", "customer@a", "customer/a", " customer"}) {
            assertThrows(CustomerFailure.class, () -> CustomerAccountRules.requireUsername(rejected),
                    "应拒绝用户名：" + rejected);
        }
    }

    @Test
    void passwordAccepts8To64CharactersWithinTheEncoderByteLimit() {
        assertEquals("Commerce1!", CustomerAccountRules.requirePassword("Commerce1!", "新密码"));
        assertEquals("a".repeat(64), CustomerAccountRules.requirePassword("a".repeat(64), "新密码"));
        // 24 个三字节字符为 72 字节，正好处于编码器上限。
        assertEquals("密".repeat(24), CustomerAccountRules.requirePassword("密".repeat(24), "新密码"));
    }

    @Test
    void passwordRejectsShortLongBlankAndOversizedByteValues() {
        for (String rejected : new String[] {null, "", "       ", "1234567", "a".repeat(65), "密".repeat(25)}) {
            assertThrows(CustomerFailure.class, () -> CustomerAccountRules.requirePassword(rejected, "新密码"),
                    "应拒绝密码长度：" + (rejected == null ? "null" : rejected.length()));
        }
    }

    @Test
    void nicknameIsTrimmedAndMayBeCleared() {
        assertEquals("小橙", CustomerAccountRules.normalizeNickname("  小橙  "));
        assertEquals("n".repeat(50), CustomerAccountRules.normalizeNickname("n".repeat(50)));
        assertNull(CustomerAccountRules.normalizeNickname(null));
        assertNull(CustomerAccountRules.normalizeNickname("   "));
    }

    @Test
    void nicknameRejectsValuesLongerThan50Characters() {
        assertThrows(CustomerFailure.class, () -> CustomerAccountRules.normalizeNickname("n".repeat(51)));
        assertThrows(CustomerFailure.class, () -> CustomerAccountRules.normalizeNickname("  " + "n".repeat(51) + "  "));
    }
}
