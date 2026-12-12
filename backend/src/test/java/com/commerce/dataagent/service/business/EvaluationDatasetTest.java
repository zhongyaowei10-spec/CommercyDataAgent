package com.commerce.dataagent.service.business;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** 显式启用；只创建本任务容器内 commerce_eval_ 前缀的新库，不清理已有库。 */
@EnabledIfEnvironmentVariable(named="COMMERCE_EVAL_IT",matches="true")
class EvaluationDatasetTest {
    @Test void loadsGeneratedLedgerIntoFreshMigratedSchemaAndVerifiesBalances() throws Exception {
        String schema=System.getenv().getOrDefault("COMMERCE_EVAL_SCHEMA","commerce_eval_golden");
        EvaluationDatasetLoader.load(schema,System.getenv("COMMERCE_EVAL_FILE"));
        try (Connection c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:13319/"+schema+"?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true","commerce","commerce-test"); Statement s=c.createStatement()) {
            assertEquals(0,BusinessMigrationTest.number(s,"SELECT COUNT(*) FROM skus s WHERE s.stock_quantity<>(SELECT SUM(m.stock_delta) FROM inventory_movements m WHERE m.sku_id=s.id) OR s.reserved_quantity<>(SELECT SUM(m.reserved_delta) FROM inventory_movements m WHERE m.sku_id=s.id)"));
            assertEquals(0,BusinessMigrationTest.number(s,"SELECT COUNT(*) FROM orders o JOIN order_events e ON e.order_id=o.id WHERE e.amount<>o.total_amount"));
            if ("commerce_eval_golden".equals(schema)) {
                try (ResultSet r=s.executeQuery("SELECT SUM(amount) FROM order_events WHERE event_type='PAYMENT'")) { assertTrue(r.next());assertEquals(new java.math.BigDecimal("1095.00"),r.getBigDecimal(1)); }
                assertEquals(12,BusinessMigrationTest.number(s,"SELECT COUNT(*) FROM orders"));
            }
        }
    }
}
