package com.commerce.dataagent.service.media;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 PG 验证 V021 扩展迁移逐条回填、复合外键/位置/状态约束与失败原子性。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_MEDIA_IT", matches = "true")
class ProductImageMigrationExpandTest {

    private static final String BASE = "jdbc:postgresql://127.0.0.1:15439/";

    @Test
    void expandBackfillsEveryLinkAndEnforcesConstraints() throws Exception {
        String database = "commerce_image_expand_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String url = BASE + database;
        Path mediaRoot = Path.of(System.getProperty("java.io.tmpdir"),
                "commerce-image-expand-" + UUID.randomUUID().toString().substring(0, 8));
        Files.createDirectories(mediaRoot.resolve("fixture"));
        try (Connection admin = DriverManager.getConnection(BASE + "postgres", "eval_bootstrap", "bootstrap-test");
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
        }
        StringBuilder bootstrap = new StringBuilder();
        for (String line : Files.readString(Path.of("../scripts/postgresql/001-bootstrap.sql")).split("\\R")) {
            if (line.startsWith("\\") || line.startsWith("CREATE ROLE ")) {
                continue;
            }
            bootstrap.append(line.replace(":\"database\"", "\"" + database + "\"")).append('\n');
        }
        try (Connection c = DriverManager.getConnection(url, "eval_bootstrap", "bootstrap-test");
             Statement statement = c.createStatement()) {
            statement.execute(bootstrap.toString());
        }
        Flyway.configure().dataSource(url, "commerce_migrator", "migration-test")
                .defaultSchema("commerce").createSchemas(false)
                .locations("classpath:db/migration/postgresql").target("19").load().migrate();
        try (Connection seed = DriverManager.getConnection(url, "eval_bootstrap", "bootstrap-test");
             Statement statement = seed.createStatement()) {
            seed.setAutoCommit(false);
            statement.execute("SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation");
            statement.execute(Files.readString(Path.of("../backend/src/main/resources/db/seed/postgresql/V004__demo_seed.sql")));
            seed.commit();
        }
        Map<String, String> digests = new HashMap<>();
        for (long id : new long[]{2001, 2002, 2003, 2005, 2006, 2007, 2008}) {
            String content = "fixture-image-" + id;
            Files.writeString(mediaRoot.resolve("fixture/" + id + ".png"), content, StandardCharsets.UTF_8);
            digests.put(":sha" + id, sha256(content));
        }
        try (Connection c = DriverManager.getConnection(url, "commerce_app", "app-test")) {
            c.setAutoCommit(false);
            String sql = Files.readString(Path.of("../backend/src/test/resources/db/migration-baseline/product-image-baseline.sql"));
            for (Map.Entry<String, String> entry : digests.entrySet()) {
                sql = sql.replace(entry.getKey(), entry.getValue());
            }
            try (Statement statement = c.createStatement()) {
                statement.execute(sql);
            }
            c.commit();
        }

        String beforeOrders = scalar(url, "SELECT count(*) || ':' || COALESCE(SUM(total_amount),0) FROM commerce.orders");
        String beforeRevision = scalar(url, "SELECT revision FROM commerce.products WHERE id = 1001");

        Flyway.configure().dataSource(url, "commerce_migrator", "migration-test")
                .defaultSchema("commerce").createSchemas(false)
                .locations("classpath:db/migration/postgresql").target("21").load().migrate();

        try (Connection c = DriverManager.getConnection(url, "commerce_app", "app-test");
             Statement statement = c.createStatement()) {
            try (var rs = statement.executeQuery("""
                    SELECT a.id, a.product_id, a.position, a.bound_at::text, a.status, m.is_primary
                    FROM commerce.media_assets a
                    LEFT JOIN commerce.product_media m ON m.asset_id = a.id
                    WHERE a.product_id IS NOT NULL OR m.asset_id IS NOT NULL
                    ORDER BY a.id""")) {
                int count = 0;
                while (rs.next()) {
                    count++;
                    assertTrue(rs.getLong(2) > 0, "已绑定资产必须有商品归属");
                    assertEquals("READY_BOUND", rs.getString(5));
                    assertNotNull(rs.getString(4), "bound_at 应保留原关联时间");
                    assertEquals(rs.getBoolean(6), rs.getLong(1) == primaryOf(c, rs.getLong(2)));
                }
                assertEquals(4, count, "三图商品与单图商品共四条绑定");
            }
            assertEquals(beforeRevision, scalar(c, "SELECT revision FROM commerce.products WHERE id = 1001"));
            assertEquals(beforeOrders, scalar(c, "SELECT count(*) || ':' || COALESCE(SUM(total_amount),0) FROM commerce.orders"));
            assertNull(scalar(c, "SELECT primary_asset_id FROM commerce.products WHERE id = 1002"));
            assertEquals("2002", scalar(c, "SELECT primary_asset_id FROM commerce.products WHERE id = 1001"));
            assertNull(scalar(c, "SELECT product_id FROM commerce.media_assets WHERE id = 2006"));
            assertNull(scalar(c, "SELECT bound_at FROM commerce.media_assets WHERE id = 2006"));

            assertThrows(SQLException.class, () -> {
                try (Statement s = c.createStatement()) {
                    s.execute("UPDATE commerce.products SET primary_asset_id = 2001 WHERE id = 1003");
                }
            }, "跨商品主图必须被复合外键拒绝");
            assertThrows(SQLException.class, () -> {
                try (Statement s = c.createStatement()) {
                    s.execute("UPDATE commerce.media_assets SET position = 3 WHERE id = 2001");
                }
            }, "同商品重复位置必须失败");
            assertThrows(SQLException.class, () -> {
                try (Statement s = c.createStatement()) {
                    s.execute("UPDATE commerce.media_assets SET status = 'READY_UNBOUND' WHERE id = 2001");
                }
            }, "绑定状态与归属矛盾必须失败");

            // 失败原子性：在同一事务内写入后制造约束失败并回滚，扩展后的数据保持完整。
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) {
                s.execute("UPDATE commerce.products SET revision = revision + 1 WHERE id = 1001");
                s.execute("UPDATE commerce.media_assets SET position = 3 WHERE id = 2001");
                c.commit();
                throw new AssertionError("重复位置应阻止提交");
            } catch (SQLException failure) {
                c.rollback();
            } finally {
                c.setAutoCommit(true);
            }
            assertEquals(beforeRevision, scalar(c, "SELECT revision FROM commerce.products WHERE id = 1001"));
        }
    }

    private static long primaryOf(Connection c, long productId) throws SQLException {
        String value = scalar(c, "SELECT primary_asset_id FROM commerce.products WHERE id = " + productId);
        return value == null ? -1L : Long.parseLong(value);
    }

    private static String scalar(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            String value = rs.getString(1);
            return rs.wasNull() ? null : value;
        }
    }

    private static String scalar(String url, String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, "commerce_app", "app-test")) {
            return scalar(c, sql);
        }
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
