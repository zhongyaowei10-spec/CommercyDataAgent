package com.commerce.dataagent.service.media;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 PG 验证 V022 收缩后反向转换保留新增订单、图片与修订号并可再次升级。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_MEDIA_IT", matches = "true")
class ProductImageMigrationReverseTest {

    private static final String BASE = "jdbc:postgresql://127.0.0.1:15439/";

    @Test
    void contractThenReverseKeepsNewOrdersAndImagesAndAllowsReupgrade() throws Exception {
        String database = "commerce_image_reverse_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String url = BASE + database;
        Path mediaRoot = Path.of(System.getProperty("java.io.tmpdir"),
                "commerce-image-reverse-" + UUID.randomUUID().toString().substring(0, 8));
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
        flyway(url, "19");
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
            String fixture = Files.readString(Path.of("../backend/src/test/resources/db/migration-baseline/product-image-baseline.sql"));
            for (Map.Entry<String, String> entry : digests.entrySet()) {
                fixture = fixture.replace(entry.getKey(), entry.getValue());
            }
            try (Statement statement = c.createStatement()) {
                statement.execute(fixture);
            }
            c.commit();
        }

        flyway(url, "21");
        // 放量后新增订单、上传新图片并切换主图，修订号递增。
        try (Connection c = DriverManager.getConnection(url, "commerce_app", "app-test");
             Statement statement = c.createStatement()) {
            statement.execute("INSERT INTO commerce.orders (id, order_number, customer_id, order_status, total_amount) "
                    + "VALUES (9002, 'IMG-AFTER-RELEASE', 1, 'PAID', 60.00)");
            statement.execute("INSERT INTO commerce.media_assets "
                    + "(id, object_key, format, byte_size, width, height, sha256, status, uploaded_by, product_id, position, bound_at) "
                    + "VALUES (2050, 'fixture/2050.png', 'PNG', 16, 2, 2, '" + sha256("fixture-image-2050")
                    + "', 'READY_BOUND', 3, 1001, 9, CURRENT_TIMESTAMP(6))");
            statement.execute("UPDATE commerce.products SET primary_asset_id = 2050, revision = 9 WHERE id = 1001");
        }
        flyway(url, "22");
        try (Connection c = DriverManager.getConnection(url, "commerce_app", "app-test")) {
            assertFalse(hasColumn(c, "commerce.products", "image_url"));
            assertFalse(hasTable(c, "commerce.product_media"));
            assertEquals("2050", scalar(c, "SELECT primary_asset_id::text FROM commerce.products WHERE id = 1001"));
        }

        String reverseSql = reverseScriptSql();
        try (Connection c = DriverManager.getConnection(url, "commerce_migrator", "migration-test")) {
            c.setAutoCommit(false);
            for (String part : reverseSql.split(";")) {
                String statement = part.trim();
                if (statement.isEmpty()) {
                    continue;
                }
                try (Statement s = c.createStatement()) {
                    s.execute(statement);
                }
            }
            c.commit();
        }
        try (Connection c = DriverManager.getConnection(url, "commerce_app", "app-test")) {
            assertTrue(hasColumn(c, "commerce.products", "image_url"));
            assertTrue(hasTable(c, "commerce.product_media"));
            assertFalse(hasColumn(c, "commerce.products", "primary_asset_id"));
            assertFalse(hasColumn(c, "commerce.media_assets", "product_id"));
            assertEquals("/api/media/2050", scalar(c, "SELECT image_url FROM commerce.products WHERE id = 1001"));
            assertEquals("9", scalar(c, "SELECT revision::text FROM commerce.products WHERE id = 1001"));
            assertEquals("2", scalar(c, "SELECT count(*)::text FROM commerce.orders WHERE id IN (9001, 9002)"));
            assertEquals("1", scalar(c, "SELECT count(*)::text FROM commerce.product_media WHERE asset_id = 2050 AND is_primary"));
            assertEquals("4", scalar(c, "SELECT count(*)::text FROM commerce.product_media WHERE product_id = 1001"));
        }
        try (Connection migrator = DriverManager.getConnection(url, "commerce_migrator", "migration-test")) {
            assertEquals("019", scalar(migrator, "SELECT MAX(version)::text FROM commerce.flyway_schema_history"));
        }

        // 反向转换后仍可再次按相同顺序升级，证明工具可重入。
        flyway(url, "21");
        flyway(url, "22");
        try (Connection c = DriverManager.getConnection(url, "commerce_app", "app-test")) {
            assertEquals("2050", scalar(c, "SELECT primary_asset_id::text FROM commerce.products WHERE id = 1001"));
            assertEquals("2", scalar(c, "SELECT count(*)::text FROM commerce.orders WHERE id IN (9001, 9002)"));
        }
    }

    private static void flyway(String url, String target) {
        Flyway.configure().dataSource(url, "commerce_migrator", "migration-test")
                .defaultSchema("commerce").createSchemas(false)
                .locations("classpath:db/migration/postgresql").target(target).load().migrate();
    }

    private static String reverseScriptSql() throws Exception {
        String script = Files.readString(Path.of("../scripts/product-image-reverse.py"));
        int start = script.indexOf("REVERSE_SQL = \"\"\"");
        int end = script.indexOf("\"\"\"", start + 17);
        assertTrue(start >= 0 && end > start, "反向转换脚本应包含 REVERSE_SQL");
        return script.substring(start + 17, end);
    }

    private static boolean hasColumn(Connection c, String table, String column) throws Exception {
        String[] parts = table.split("\\.");
        try (Statement s = c.createStatement();
             var rs = s.executeQuery("SELECT count(*) FROM information_schema.columns WHERE table_schema='"
                     + parts[0] + "' AND table_name='" + parts[1] + "' AND column_name='" + column + "'")) {
            rs.next();
            return rs.getInt(1) == 1;
        }
    }

    private static boolean hasTable(Connection c, String table) throws Exception {
        String[] parts = table.split("\\.");
        try (Statement s = c.createStatement();
             var rs = s.executeQuery("SELECT to_regclass('" + table + "')")) {
            rs.next();
            return rs.getString(1) != null;
        }
    }

    private static String scalar(Connection c, String sql) throws Exception {
        try (Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
            rs.next();
            String value = rs.getString(1);
            return rs.wasNull() ? null : value;
        }
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
