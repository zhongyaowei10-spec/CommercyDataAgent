package com.commerce.dataagent.integration.query;

import com.commerce.dataagent.domain.dto.sql.ValidatedSql;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="COMMERCE_PG_AGENT_IT",matches="true")
class ReadOnlyQueryClientTest {
    private static final int PORT = 15439;
    private final ReadOnlyQueryClient client=new ReadOnlyQueryClient(true,
        "jdbc:postgresql://127.0.0.1:" + PORT + "/commerce_agent_test","commerce_query","query-test","commerce_app");

    private static ValidatedSql query(String sql,List<Object> parameters,String schema) {
        return new ValidatedSql(sql,parameters,schema,java.util.Set.of(),"commerce_agent_test","POSTGRESQL","PG-SQL-1");
    }

    @Test void readsApprovedViewWithDecimalAndNeverFallsBackToWriter() {
        assertFalse(client.execute(query("SELECT id,total_amount FROM q_orders ORDER BY id",List.of(),"analytics_query")).rows().isEmpty());
        assertThrows(IllegalStateException.class,()->new ReadOnlyQueryClient(true,
            "jdbc:postgresql://127.0.0.1:" + PORT + "/commerce_agent_test","commerce_app","app-test","commerce_app"));
        assertThrows(IllegalStateException.class,()->new ReadOnlyQueryClient(false,"","","","commerce").execute(
            query("SELECT id FROM q_orders",List.of(),"analytics_query")));
    }
    @Test void rejectsAnAccountWithWriteGrantsEvenWhenUsernameDiffersFromWriter() {
        ReadOnlyQueryClient misconfigured=new ReadOnlyQueryClient(true,"jdbc:postgresql://127.0.0.1:" + PORT + "/commerce_agent_test","commerce_app","app-test","other-writer");
        assertThrows(IllegalStateException.class,()->misconfigured.execute(query("SELECT id FROM q_orders",List.of(),"analytics_query")));
    }
    @Test void timesOutAndClosesTheSlowQuery() {
        long start=System.nanoTime();
        // 单独测试执行器的取消契约；正常候选的SLEEP会更早被AST策略拒绝。
        assertThrows(IllegalStateException.class,()->client.execute(query("SELECT pg_sleep(10)",List.of(),"analytics_query")));
        assertTrue((System.nanoTime()-start)/1_000_000<8500);
        assertFalse(client.execute(query("SELECT id FROM q_orders LIMIT 1",List.of(),"analytics_query")).rows().isEmpty());
    }
    @Test void totalDeadlineAbortsQueryBeforeSqlTimeout() throws Exception {
        long start=System.nanoTime();
        assertThrows(IllegalStateException.class,()->client.execute(query("SELECT pg_sleep(10) AS deadline_probe",List.of(),"analytics_query"),250));
        assertTrue((System.nanoTime()-start)/1_000_000<2000);
        try(java.sql.Connection connection=java.sql.DriverManager.getConnection("jdbc:postgresql://127.0.0.1:" + PORT + "/commerce_agent_test","commerce_query","query-test");
                java.sql.Statement statement=connection.createStatement();
                java.sql.ResultSet active=statement.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE pid<>pg_backend_pid() AND usename='commerce_query' AND state='active' AND query LIKE '%deadline_probe%'")) {
            assertTrue(active.next());assertEquals(0,active.getInt(1),"超时后服务器不能继续执行已取消查询");
        }
    }
    @Test void reportsTruncatedResultsAtOneThousandRows() {
        String sql="SELECT x FROM generate_series(1,1100) AS x";
        assertTrue(client.execute(query(sql,List.of(),"analytics_query")).truncated());
    }

    @Test void preservesDecimalNullUtcAndBoundInjectionAsData() {
        com.commerce.dataagent.domain.dto.sql.SqlResult result=client.execute(query(
                "SELECT CAST(123456789012345678.99 AS numeric(30,2)) AS amount,CAST(NULL AS numeric) AS missing,0 AS zero,CAST(? AS timestamptz) AS event",
                List.of(java.time.Instant.parse("2026-12-09T00:00:00Z")),"analytics_query"));
        assertEquals(4,result.columns().size());
        assertEquals(0,new java.math.BigDecimal("123456789012345678.99").compareTo((java.math.BigDecimal)result.rows().getFirst().getFirst()));
        assertNull(result.rows().getFirst().get(1));
        assertEquals(0,((Number)result.rows().getFirst().get(2)).intValue());
        assertEquals("2026-12-09T00:00:00Z",result.rows().getFirst().get(3));
        assertNull(client.execute(query("SELECT CAST(NULL AS numeric) AS missing",List.of(),"analytics_query")).rows().getFirst().getFirst());
        assertTrue(client.execute(query("SELECT id FROM q_orders WHERE order_number=?",List.of("' OR 1=1 --"),"analytics_query")).rows().isEmpty());
    }

    @Test void classifiesPgErrorsAndDatabaseMismatchWithoutRawSqlFeedback() {
        com.commerce.dataagent.exception.SqlQueryFailure wrong=assertThrows(com.commerce.dataagent.exception.SqlQueryFailure.class,
                ()->client.execute(new ValidatedSql("SELECT id FROM q_orders",List.of(),"analytics_query",java.util.Set.of(),"wrong_database","POSTGRESQL","PG-SQL-1")));
        assertEquals("QUERY_CATALOG_MISMATCH",wrong.getCode());
        assertEquals("QUERY_CATALOG_MISMATCH",assertThrows(com.commerce.dataagent.exception.SqlQueryFailure.class,
                ()->client.execute(query("SELECT missing_column FROM q_orders",List.of(),"analytics_query"))).getCode());
        assertEquals("QUERY_PARAMETER_ERROR",assertThrows(com.commerce.dataagent.exception.SqlQueryFailure.class,
                ()->client.execute(query("SELECT CAST(? AS bigint)",List.of("not-a-number"),"analytics_query"))).getCode());
        assertEquals("QUERY_PERMISSION_DENIED",assertThrows(com.commerce.dataagent.exception.SqlQueryFailure.class,
                ()->client.execute(query("SELECT id FROM commerce.orders",List.of(),"analytics_query"))).getCode());
    }

    @Test void extraColumnGrantIsRejectedBeforeExecutingApprovedView() throws Exception {
        try(java.sql.Connection owner=java.sql.DriverManager.getConnection("jdbc:postgresql://127.0.0.1:15439/commerce_agent_test","commerce_migrator","migration-test");
                java.sql.Statement ddl=owner.createStatement()) {
            ddl.execute("GRANT SELECT(id) ON commerce.orders TO commerce_query");
            try {
                assertEquals("QUERY_PERMISSION_DENIED",assertThrows(com.commerce.dataagent.exception.SqlQueryFailure.class,
                        ()->client.execute(query("SELECT id FROM q_orders",List.of(),"analytics_query"))).getCode());
            } finally { ddl.execute("REVOKE SELECT(id) ON commerce.orders FROM commerce_query"); }
        }
        assertFalse(client.execute(query("SELECT id FROM q_orders",List.of(),"analytics_query")).rows().isEmpty());
    }

    @Test void capsResultBytesAndRecoversAfterLockDeadline() throws Exception {
        assertTrue(client.execute(query("SELECT repeat(?,1100000) AS text",List.of("x"),"analytics_query")).truncated());
        try(java.sql.Connection owner=java.sql.DriverManager.getConnection("jdbc:postgresql://127.0.0.1:15439/commerce_agent_test","commerce_migrator","migration-test");
                java.sql.Statement ddl=owner.createStatement()) {
            owner.setAutoCommit(false);
            ddl.execute("LOCK TABLE commerce.orders IN ACCESS EXCLUSIVE MODE");
            try {
                assertEquals("QUERY_TIMEOUT",assertThrows(com.commerce.dataagent.exception.SqlQueryFailure.class,
                        ()->client.execute(query("SELECT id FROM q_orders",List.of(),"analytics_query"),350)).getCode());
            } finally { owner.rollback(); }
        }
        assertFalse(client.execute(query("SELECT id FROM q_orders",List.of(),"analytics_query")).rows().isEmpty());
    }
}
