package com.commerce.dataagent.service.business;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import com.commerce.dataagent.mapper.AccountMapper;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

/** 使用独立 PG 实例验证初始化与真实权限，不接触旧环境。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_POSTGRES_IT", matches = "true")
class BusinessMigrationTest {
    private static final String URL = "jdbc:postgresql://127.0.0.1:15439/commerce_foundation_test";
    private static Flyway flyway;

    @BeforeAll
    static void initialize() {
        flyway = Flyway.configure().dataSource(URL, "commerce_migrator", "migration-test")
                .defaultSchema("commerce").schemas("commerce", "knowledge", "evaluation", "analytics_query")
                .createSchemas(false).locations("classpath:db/migration/postgresql", "classpath:db/seed/postgresql")
                .failOnMissingLocations(true).cleanDisabled(true).load();
        flyway.migrate();
    }

    @Test
    void restartPreservesAdministratorChangesAndDoesNotDuplicateSeeds() throws Exception {
        try (Connection connection = open("commerce_app", "app-test"); Statement sql = connection.createStatement()) {
            sql.executeUpdate("UPDATE knowledge.analytics_fields SET label='已维护口径' WHERE field_id='LINE_AMOUNT'");
            flyway.migrate();
            assertEquals("已维护口径", scalar(sql, "SELECT label FROM knowledge.analytics_fields WHERE field_id='LINE_AMOUNT'"));
            assertEquals("5", scalar(sql, "SELECT count(*) FROM commerce.accounts"));
            assertEquals("2", scalar(sql, "SELECT count(*) FROM commerce.inventory_movements WHERE movement_type='OPENING'"));
        }
    }

    @Test
    void generatedIdsAndIntegrityConstraintsRemainValid() throws Exception {
        try (Connection connection = open("commerce_app", "app-test"); Statement sql = connection.createStatement()) {
            sql.executeUpdate("DELETE FROM commerce.categories WHERE category_code='PG-TEST-NEW'");
            assertTrue(Long.parseLong(scalar(sql, "INSERT INTO commerce.categories(name,category_code) VALUES ('PG测试新增分类','PG-TEST-NEW') RETURNING id")) > 2);
            assertThrows(SQLException.class, () -> sql.executeUpdate("UPDATE commerce.skus SET reserved_quantity=stock_quantity+1 WHERE id=1"));
            assertEquals("2", scalar(sql, "SELECT count(*) FROM commerce.products"));
            assertEquals("13", scalar(sql, "SELECT count(*) FROM knowledge.schema_tables WHERE version='S1'"));
            assertTrue(Long.parseLong(scalar(sql, "SELECT count(*) FROM knowledge.schema_columns WHERE version='S1'")) > 100);
        }
    }

    @Test
    void queryRoleCanReadOnlyApprovedViews() throws Exception {
        try (Connection connection = open("commerce_query", "query-test"); Statement sql = connection.createStatement()) {
            // 关闭默认只读后仍须由真实授权阻止写入，不能只证明会话标志生效。
            sql.execute("SET default_transaction_read_only=off");
            assertEquals("2", scalar(sql, "SELECT count(*) FROM analytics_query.q_skus"));
            for (String query : new String[] {"SELECT * FROM commerce.accounts", "SELECT * FROM knowledge.analytics_rules",
                    "SELECT * FROM evaluation.evaluation_cases", "CREATE TABLE analytics_query.bypass(id int)",
                    "CREATE TEMP TABLE bypass(id int)", "SET ROLE commerce_migrator", "SELECT pg_read_file('/etc/passwd')",
                    "UPDATE analytics_query.q_skus SET stock_quantity=1"}) {
                assertThrows(SQLException.class, () -> sql.execute(query), query);
            }
            assertEquals("f", scalar(sql, "SELECT rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls FROM pg_roles WHERE rolname=current_user"));
        }
    }

    @Test
    void runtimeHasNoDdlOrRoleEscalationAndReferenceRoleHasNoStandards() throws Exception {
        try (Connection connection = open("commerce_app", "app-test"); Statement sql = connection.createStatement()) {
            assertThrows(SQLException.class, () -> sql.execute("CREATE TABLE commerce.bypass(id int)"));
            assertThrows(SQLException.class, () -> sql.execute("CREATE ROLE bypass"));
            assertThrows(SQLException.class, () -> sql.execute("SET ROLE commerce_migrator"));
        }
        try (Connection connection = open("commerce_reference", "reference-test"); Statement sql = connection.createStatement()) {
            assertThrows(SQLException.class, () -> sql.execute("SELECT * FROM evaluation.evaluation_cases"));
            assertThrows(SQLException.class, () -> sql.execute("SELECT * FROM commerce.orders"));
        }
    }

    @Test
    void existingAccountMappingWorksOnPostgres() {
        UnpooledDataSource source = new UnpooledDataSource("org.postgresql.Driver", URL, "commerce_app", "app-test");
        Configuration configuration = new Configuration(new Environment("pg", new JdbcTransactionFactory(), source));
        configuration.addMapper(AccountMapper.class);
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession()) {
            assertTrue(session.getMapper(AccountMapper.class).findByUsername("admin").isPresent());
            assertTrue(session.getMapper(AccountMapper.class).findByUsername("unknown").isEmpty());
        }
    }

    @Test
    void schemaChangesAreTransactionalAndInitializationIsComplete() throws Exception {
        Flyway failing = Flyway.configure().dataSource(URL, "commerce_migrator", "migration-test")
                .defaultSchema("commerce").createSchemas(false).cleanDisabled(true)
                .locations("classpath:db/migration/postgresql", "classpath:db/seed/postgresql", "classpath:db/failure/postgresql")
                .load();
        assertThrows(org.flywaydb.core.api.FlywayException.class, failing::migrate);
        try (Connection connection = open("commerce_migrator", "migration-test"); Statement sql = connection.createStatement()) {
            assertNull(scalar(sql, "SELECT to_regclass('commerce.failed_initialization')"));
            assertEquals("t", scalar(sql, "SELECT bool_and(success) FROM commerce.flyway_schema_history"));
            assertEquals("0", scalar(sql, "SELECT count(*) FROM commerce.flyway_schema_history WHERE version='999'"));
            assertEquals("10", scalar(sql, "SELECT count(*) FROM information_schema.tables WHERE table_schema='evaluation' AND table_type='BASE TABLE'"));
        }
    }

    @Test
    void rejectsDuplicateOpeningAndPreservesOpeningBalances() throws Exception {
        try (Connection connection = open("commerce_app", "app-test"); Statement sql = connection.createStatement()) {
            assertEquals("0", scalar(sql, "SELECT count(*) FROM commerce.skus s JOIN commerce.inventory_movements m ON m.sku_id=s.id WHERE m.movement_type='OPENING' AND (s.stock_quantity<>m.stock_after OR s.reserved_quantity<>m.reserved_after)"));
            assertThrows(SQLException.class, () -> sql.executeUpdate("INSERT INTO commerce.inventory_movements(sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,source_type,source_id,idempotency_key,actor_type,occurred_at) VALUES(1,1,'OPENING',0,0,0,0,0,0,'SEED','1','duplicate-opening','SYSTEM',CURRENT_TIMESTAMP)"));
        }
    }

    @Test
    void migratedTablesAndColumnsKeepChineseComments() throws Exception {
        try (Connection connection = open("commerce_app", "app-test"); Statement sql = connection.createStatement()) {
            assertEquals("0", scalar(sql, "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname IN ('commerce','knowledge','evaluation') AND c.relkind='r' AND c.relname<>'flyway_schema_history' AND coalesce(obj_description(c.oid),'')=''"));
            assertEquals("0", scalar(sql, "SELECT count(*) FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname IN ('commerce','knowledge','evaluation') AND c.relkind='r' AND c.relname<>'flyway_schema_history' AND a.attnum>0 AND NOT a.attisdropped AND coalesce(col_description(c.oid,a.attnum),'')=''"));
        }
    }

    @Test
    void fixedLedgerIsSeparateAndKeepsOriginalAmounts() throws Exception {
        try (Connection connection = open("commerce_migrator", "migration-test"); Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            // 测试使用同一 DDL 的隔离副本，不向应用角色开放事实或标准答案。
            String[] tables = {"accounts", "categories", "products", "skus", "customer_profiles", "orders",
                    "order_items", "order_shipments", "order_refunds", "payment_attempts", "refund_attempts",
                    "order_events", "order_status_history", "inventory_movements"};
            for (String table : tables) {
                sql.execute("CREATE TABLE evaluation_facts." + table + " (LIKE commerce." + table + " INCLUDING ALL)");
            }
            sql.execute("CREATE TABLE evaluation_facts.analytics_data_coverage (LIKE knowledge.analytics_data_coverage INCLUDING ALL)");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("evaluation/postgresql/golden-v1-ledger.sql"));
            assertEquals(0, new java.math.BigDecimal("1095.00").compareTo(new java.math.BigDecimal(scalar(sql,
                    "SELECT sum(amount) FROM evaluation_facts.order_events WHERE event_type='PAYMENT'"))));
            assertEquals(0, new java.math.BigDecimal("279.00").compareTo(new java.math.BigDecimal(scalar(sql,
                    "SELECT sum(amount) FROM evaluation_facts.order_events WHERE event_type='REFUND'"))));
            assertEquals("9", scalar(sql, "SELECT count(DISTINCT order_id) FROM evaluation_facts.order_events WHERE event_type='PAYMENT'"));
            assertEquals("0", scalar(sql, "SELECT count(*) FROM commerce.order_events"));
            connection.rollback();
        }
    }

    @Test
    void evaluationRolesAreRestrictedToPreparedFactsAndViews() throws Exception {
        try (Connection owner = open("commerce_migrator", "migration-test"); Statement ddl = owner.createStatement()) {
            ddl.execute("CREATE TABLE evaluation_facts.permission_probe(id int PRIMARY KEY)");
            ddl.execute("CREATE VIEW evaluation_query.permission_probe AS SELECT id FROM evaluation_facts.permission_probe");
            try {
                try (Connection facts = open("commerce_facts", "facts-test"); Statement sql = facts.createStatement()) {
                    sql.executeUpdate("INSERT INTO evaluation_facts.permission_probe VALUES(1)");
                    assertThrows(SQLException.class, () -> sql.execute("SELECT * FROM commerce.orders"));
                    assertThrows(SQLException.class, () -> sql.execute("CREATE TABLE evaluation_facts.forbidden(id int)"));
                }
                for (String user : new String[] {"commerce_reference", "commerce_eval_query"}) {
                    String password = user.equals("commerce_reference") ? "reference-test" : "eval-query-test";
                    try (Connection reader = open(user, password); Statement sql = reader.createStatement()) {
                        sql.execute("SET default_transaction_read_only=off");
                        assertEquals("1", scalar(sql, "SELECT id FROM evaluation_query.permission_probe"));
                        assertThrows(SQLException.class, () -> sql.execute("SELECT * FROM evaluation_facts.permission_probe"));
                        assertThrows(SQLException.class, () -> sql.execute("UPDATE evaluation_query.permission_probe SET id=2"));
                        assertThrows(SQLException.class, () -> sql.execute("SELECT * FROM evaluation.evaluation_cases"));
                    }
                }
            } finally {
                ddl.execute("DROP VIEW evaluation_query.permission_probe");
                ddl.execute("DROP TABLE evaluation_facts.permission_probe");
            }
        }
    }

    private static Connection open(String user, String password) throws SQLException {
        return DriverManager.getConnection(URL, user, password);
    }

    private static String scalar(Statement sql, String query) throws SQLException {
        try (ResultSet result = sql.executeQuery(query)) {
            assertTrue(result.next());
            return result.getString(1);
        }
    }

    // 保留现有评测账本测试共用的数值读取契约，数据库迁移不改变其断言。
    static long number(Statement sql, String query) throws SQLException {
        return Long.parseLong(scalar(sql, query));
    }
}
