package com.commerce.dataagent.domain.rule.customer;

import com.commerce.dataagent.exception.CustomerFailure;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 地址簿字段规则，长度与结算校验保持一致，并补充电话格式。 */
class CustomerAddressRulesTest {

    @Test
    void recipientAndStreetAreTrimmedAndBounded() {
        assertEquals("张小橙", CustomerAddressRules.requireRecipient("  张小橙  "));
        assertEquals("r".repeat(100), CustomerAddressRules.requireRecipient("r".repeat(100)));
        assertEquals("深圳市南山区科技园 1 号", CustomerAddressRules.requireStreet(" 深圳市南山区科技园 1 号 "));
        assertEquals("s".repeat(255), CustomerAddressRules.requireStreet("s".repeat(255)));
    }

    @Test
    void blankOrOversizedRecipientAndStreetAreRejected() {
        for (String rejected : new String[] {null, "", "   "}) {
            assertThrows(CustomerFailure.class, () -> CustomerAddressRules.requireRecipient(rejected));
            assertThrows(CustomerFailure.class, () -> CustomerAddressRules.requireStreet(rejected));
        }
        assertThrows(CustomerFailure.class, () -> CustomerAddressRules.requireRecipient("r".repeat(101)));
        assertThrows(CustomerFailure.class, () -> CustomerAddressRules.requireStreet("s".repeat(256)));
    }

    @Test
    void phoneAcceptsCommonDialingFormats() {
        assertEquals("13800138000", CustomerAddressRules.requirePhone("13800138000"));
        assertEquals("138-0013-8000", CustomerAddressRules.requirePhone(" 138-0013-8000 "));
        assertEquals("+86 138 0013 8000", CustomerAddressRules.requirePhone("+86 138 0013 8000"));
        assertEquals("(0755) 8888 6666", CustomerAddressRules.requirePhone("(0755) 8888 6666"));
    }

    @Test
    void phoneRejectsLettersTooFewDigitsAndOversizedValues() {
        for (String rejected : new String[] {null, "", "   ", "1380013800a", "abc", "1234", "13800138000#",
                "1".repeat(21), "1".repeat(33)}) {
            assertThrows(CustomerFailure.class, () -> CustomerAddressRules.requirePhone(rejected),
                    "应拒绝电话：" + rejected);
        }
    }
}
