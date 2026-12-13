package com.commerce.dataagent.integration;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SqlDeadlineTest {
    @Test
    void myBatisLimitsOnlyScopedStatementsAndPreservesShorterTransactionTimeouts() throws Throwable {
        com.commerce.dataagent.config.SqlDeadlineInterceptor interceptor = new com.commerce.dataagent.config.SqlDeadlineInterceptor();
        org.apache.ibatis.executor.statement.StatementHandler handler = org.mockito.Mockito.mock(
                org.apache.ibatis.executor.statement.StatementHandler.class);
        java.lang.reflect.Method prepare = org.apache.ibatis.executor.statement.StatementHandler.class
                .getMethod("prepare", java.sql.Connection.class, Integer.class);
        Object[] args = {null, null};
        org.apache.ibatis.plugin.Invocation invocation = new org.apache.ibatis.plugin.Invocation(handler, prepare, args);
        interceptor.intercept(invocation);
        assertNull(args[1]);
        try (SqlDeadline scope = SqlDeadline.open(4500)) {
            interceptor.intercept(invocation);
            assertTrue((Integer) args[1] > 0 && (Integer) args[1] <= 4);
            args[1] = 1;
            interceptor.intercept(invocation);
            assertEquals(1, args[1]);
            try (SqlDeadline nested = SqlDeadline.open(500)) {
                assertThrows(SqlDeadline.Expired.class, () -> interceptor.intercept(invocation));
            }
        }
    }

    @Test
    void nestedBudgetNeverExtendsDeadlineOrLeaksToNextInvocation() {
        assertFalse(SqlDeadline.active());
        try (SqlDeadline outer = SqlDeadline.open(4000)) {
            assertTrue(SqlDeadline.remaining(30000) <= 4000);
            try (SqlDeadline inner = SqlDeadline.open(10000)) {
                assertTrue(SqlDeadline.remaining(30000) <= 4000);
                assertEquals(100, SqlDeadline.remaining(100));
            }
            assertThrows(IllegalStateException.class, () -> SqlDeadline.open(0));
            assertTrue(SqlDeadline.active());
        }
        assertFalse(SqlDeadline.active());
    }
}
