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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 PG 验证图片迁移只读预检对正常与异常关系的识别，且不修改任何数据。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_MEDIA_IT", matches = "true")
class ProductImageMigrationPreflightServiceTest {

    private static final String BASE = "jdbc:postgresql://127.0.0.1:15439/";

    @Test
    void normalBaselinePassesAndAnomaliesBlockWithoutModifyingData() throws Exception {
        String database = "commerce_image_preflight_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String url = BASE + database;
        Path mediaRoot = Path.of(System.getProperty("java.io.tmpdir"),
                "commerce-image-preflight-" + UUID.randomUUID().toString().substring(0, 8));
        Files.createDirectories(mediaRoot.resolve("fixture"));
        try (Connection admin = DriverManager.getConnection(BASE + "postgres", "eval_bootstrap", "bootstrap-test");
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
        }
        StringBuilder bootstrapScript = new StringBuilder();
        for (String line : Files.readString(Path.of("../scripts/postgresql/001-bootstrap.sql")).split("\\R")) {
            if (line.startsWith("\\") || line.startsWith("CREATE ROLE ")) {
                continue;
            }
            bootstrapScript.append(line.replace(":\"database\"", "\"" + database + "\"")).append('\n');
        }
        try (Connection bootstrap = DriverManager.getConnection(url, "eval_bootstrap", "bootstrap-test");
             Statement statement = bootstrap.createStatement()) {
            statement.execute(bootstrapScript.toString());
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
        for (long id : new long[]{2001, 2002, 2003, 2005, 2006, 2007, 2008, 2009, 2010}) {
            String content = "fixture-image-" + id;
            Path file = mediaRoot.resolve("fixture/" + id + ".png");
            Files.writeString(file, content, StandardCharsets.UTF_8);
            digests.put(":sha" + id, sha256(content));
        }

        try (Connection connection = DriverManager.getConnection(url, "commerce_app", "app-test")) {
            executeFixture(connection, "product-image-baseline.sql", digests);
            ProductImageMigrationPreflightService.Report normal =
                    ProductImageMigrationPreflightService.inspect(connection, mediaRoot);
            assertTrue(normal.ok(), "正常基线应通过，实际：" + normal.issues());
            assertTrue(normal.issues().stream().anyMatch(issue -> issue.startsWith("URL_DIFFERENCE:product=1003")));
            assertTrue(normal.products().contains("product=1001,revision=8,images=3,primary=2002"));
            assertTrue(normal.products().contains("product=1002,revision=1,images=0,primary=NONE"));
            assertTrue(normal.products().contains("product=1003,revision=3,images=1,primary=2005"));
            assertTrue(normal.images().stream().anyMatch(item ->
                            item.startsWith("product=1001,asset=2002,position=3,primary=true,boundAt=")),
                    () -> "images=" + normal.images());
            assertFalse(normal.transactions().isEmpty());

            Files.delete(mediaRoot.resolve("fixture/2001.png"));
            ProductImageMigrationPreflightService.Report missing =
                    ProductImageMigrationPreflightService.inspect(connection, mediaRoot);
            assertFalse(missing.ok());
            assertTrue(missing.issues().stream().anyMatch(issue -> issue.startsWith("MISSING_FILE:asset=2001")));

            executeFixture(connection, "product-image-anomaly.sql", digests);
            String beforeInspection = counts(connection);
            ProductImageMigrationPreflightService.Report anomaly =
                    ProductImageMigrationPreflightService.inspect(connection, mediaRoot);
            assertFalse(anomaly.ok());
            assertTrue(anomaly.issues().stream().anyMatch(issue -> issue.startsWith("PRIMARY_COUNT_INVALID:product=1004")));
            assertTrue(anomaly.issues().stream().anyMatch(issue -> issue.startsWith("BOUND_WITHOUT_LINK:asset=2010")));
            assertEquals(beforeInspection, counts(connection), "只读预检不得修改数据库数据");
        }
    }

    private static void executeFixture(Connection connection, String name, Map<String, String> digests) throws Exception {
        String sql = Files.readString(Path.of("../backend/src/test/resources/db/migration-baseline/" + name));
        for (Map.Entry<String, String> entry : digests.entrySet()) {
            sql = sql.replace(entry.getKey(), entry.getValue());
        }
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
        connection.commit();
    }

    private static String counts(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement();
             var rs = statement.executeQuery(
                     "SELECT (SELECT count(*) FROM commerce.products) || ':' || "
                             + "(SELECT count(*) FROM commerce.product_media) || ':' || "
                             + "(SELECT count(*) FROM commerce.media_assets) || ':' || "
                             + "(SELECT count(*) FROM commerce.orders)")) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
