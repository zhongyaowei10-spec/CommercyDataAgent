package com.commerce.dataagent.service.business;

import java.nio.file.*;
import java.sql.*;
import org.flywaydb.core.Flyway;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 仅测试源可用的装载器；限制固定测试端口、库名前缀和工作树内文件。 */
final class EvaluationDatasetLoader {
    private EvaluationDatasetLoader() { }
    static void load(String schema,String file) throws Exception {
        if (schema==null || !schema.matches("commerce_eval_[a-z0-9_]{1,30}") || file==null) { throw new IllegalArgumentException("必须指定隔离评测库及生成文件。"); }
        Path root=Files.isDirectory(Path.of("evaluation")) ? Path.of("").toAbsolutePath() : Path.of("..").toAbsolutePath().normalize();
        Path data=Path.of(file).toAbsolutePath().normalize();
        if (!data.startsWith(root) || !Files.isRegularFile(data)) { throw new IllegalArgumentException("只装载当前工作树内的生成文件。"); }
        JsonNode dataset=JsonMapper.builder().build().readTree(Files.readString(data));
        String hash=dataset.get("manifest").get("sha256").asText();
        if (!hash.matches("[a-f0-9]{64}") || dataset.get("statements").size()>50000) { throw new IllegalArgumentException("数据清单无效。"); }
        String host="jdbc:mysql://127.0.0.1:13319/";
        String suffix="?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
        try (Connection c=DriverManager.getConnection(host+suffix,"root","commerce-test-root");Statement s=c.createStatement()) {
            s.execute("CREATE DATABASE IF NOT EXISTS `"+schema+"` CHARACTER SET utf8mb4");
        }
        String url=host+schema+suffix;
        Flyway.configure().dataSource(url,"root","commerce-test-root").locations("classpath:db/migration").load().migrate();
        try (Connection c=DriverManager.getConnection(url,"root","commerce-test-root");Statement s=c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS evaluation_dataset_manifest (singleton_id INT NOT NULL PRIMARY KEY COMMENT '唯一清单',dataset_hash VARCHAR(64) NOT NULL COMMENT '数据摘要',descriptor JSON NOT NULL COMMENT '生成清单',created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '装载时间') COMMENT='隔离评测数据清单'");
            boolean already=false;
            try (ResultSet r=s.executeQuery("SELECT dataset_hash FROM evaluation_dataset_manifest WHERE singleton_id=1")) {
                if (r.next()) {
                    if (!hash.equals(r.getString(1))) { throw new IllegalStateException("已有数据集摘要不同，禁止覆盖；请换用新评测库名。"); }
                    already=true;
                }
            }
            if (!already) {
                try (ResultSet r=s.executeQuery("SELECT COUNT(*) FROM accounts")) {
                    r.next();if (r.getLong(1)!=0) { throw new IllegalStateException("库中已有业务数据，禁止覆盖。"); }
                }
                c.setAutoCommit(false);
                try {
                    for (JsonNode statement:dataset.get("statements")) {
                        String sql=statement.asText();if (sql.length()>1048576) { throw new IllegalArgumentException("装载语句过长。"); }
                        s.executeUpdate(sql);
                    }
                    try (PreparedStatement marker=c.prepareStatement("INSERT INTO evaluation_dataset_manifest VALUES(1,?,?,CURRENT_TIMESTAMP(6))")) {
                        marker.setString(1,hash);marker.setString(2,dataset.get("manifest").toString());marker.executeUpdate();
                    }
                    c.commit();
                } catch (Exception failure) { c.rollback();throw failure; }
                finally { c.setAutoCommit(true); }
            }
            String querySchema=schema+"_query";
            s.execute("GRANT ALL PRIVILEGES ON `"+schema+"`.* TO 'commerce'@'%'");
            s.execute("CREATE USER IF NOT EXISTS 'commerce_query'@'%' IDENTIFIED BY 'query-test'");
            String script=Files.readString(root.resolve("scripts/provision-query.sql"));
            script=script.replace("commerce_query.",querySchema+".").replace("DATABASE IF NOT EXISTS commerce_query ","DATABASE IF NOT EXISTS "+querySchema+" ")
                .replace("FROM commerce.","FROM "+schema+".").replace("ON commerce.","ON "+schema+".");
            StringBuilder sql=new StringBuilder();
            for (String line:script.split("\\R")) {
                int comment=line.indexOf("--");sql.append(comment<0 ? line : line.substring(0,comment)).append('\n');
            }
            for (String statement:sql.toString().split(";")) { if (!statement.isBlank()) { s.execute(statement); } }
            try (PreparedStatement update=c.prepareStatement("UPDATE schema_tables SET physical_schema=? WHERE version='S1'")) { update.setString(1,querySchema);update.executeUpdate(); }
        }
    }
}
