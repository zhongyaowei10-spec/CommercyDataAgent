package com.commerce.dataagent.service.business;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

/** 只连接本任务的隔离库；验证升级真实数据和数据库约束。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_BUSINESS_IT", matches = "true")
class BusinessMigrationTest {
    static final String URL = "jdbc:mysql://127.0.0.1:13319/commerce?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";

    @BeforeAll
    static void migrate() {
        Flyway baseline = Flyway.configure().dataSource(URL, "commerce", "commerce-test")
                .locations("classpath:db/migration", "classpath:db/demo").target("9").load();
        baseline.migrate();
        Flyway.configure().dataSource(URL, "commerce", "commerce-test")
                .locations("classpath:db/migration", "classpath:db/demo").load().migrate();
    }

    @Test
    void backfillsProductsAndOpeningStockWithoutInventingHistory() throws Exception {
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            assertEquals(2, number(statement, "SELECT COUNT(*) FROM products"));
            assertEquals(2, number(statement, "SELECT COUNT(*) FROM inventory_movements WHERE movement_type='OPENING'"));
            assertEquals(0, number(statement, "SELECT COUNT(*) FROM orders WHERE created_at IS NULL AND payment_expires_at IS NOT NULL"));
            assertEquals(0, number(statement, "SELECT COUNT(*) FROM skus s JOIN inventory_movements m ON m.sku_id=s.id WHERE s.stock_quantity<>m.stock_after OR s.reserved_quantity<>m.reserved_after"));
            assertEquals(2, number(statement, "SELECT COUNT(*) FROM order_status_history WHERE event_kind='MIGRATION_SNAPSHOT' AND occurred_at IS NULL"));
        }
    }

    @Test
    void everyNewTableAndColumnHasChineseComment() throws Exception {
        String tables = "'products','customer_profiles','inventory_movements','order_status_history','payment_attempts','refund_attempts'";
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            assertEquals(6, number(statement, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN (" + tables + ")"));
            assertEquals(0, number(statement, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN (" + tables + ") AND table_comment=''"));
            assertEquals(0, number(statement, "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name IN (" + tables + ") AND column_comment=''"));
        }
    }

    @Test
    void rejectsInventedInventoryBalancesAndDuplicateOpening() throws Exception {
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            assertThrows(java.sql.SQLException.class, () -> statement.executeUpdate("UPDATE skus SET reserved_quantity=stock_quantity+1 WHERE id=1"));
            assertThrows(java.sql.SQLException.class, () -> statement.executeUpdate("INSERT INTO inventory_movements (sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,source_type,source_id,idempotency_key,actor_type,occurred_at) VALUES (1,1,'OPENING',0,0,0,0,0,0,'MIGRATION','1','opening','SYSTEM',CURRENT_TIMESTAMP(6))"));
        }
    }

    static Connection open() throws Exception {
        return DriverManager.getConnection(URL, "commerce", "commerce-test");
    }

    static long number(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getLong(1);
        }
    }
}
