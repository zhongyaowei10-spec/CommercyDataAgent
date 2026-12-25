package com.commerce.dataagent.service.agent;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgentKnowledgeSeedTest {
    @Test
    void sharedSuccessEventFieldDefinitionCoversBothPaymentAndRefundRules() throws Exception {
        String migration;
        try (java.io.InputStream input = getClass().getResourceAsStream("/db/migration/postgresql/V003__knowledge_seed.sql")) {
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(migration.contains("'FIELD_DEFINITION','成功事件时间'"));
        assertFalse(migration.contains("'FIELD_DEFINITION','退款成功时间'"));
    }
}
