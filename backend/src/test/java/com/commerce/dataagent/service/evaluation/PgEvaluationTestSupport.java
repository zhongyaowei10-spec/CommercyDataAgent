package com.commerce.dataagent.service.evaluation;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.ByteArrayResource;

/** 仅连接本次专用15439容器；初始化使用独立角色，测试结束由容器生命周期清理。 */
public final class PgEvaluationTestSupport {
    public static void identity(com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext context) {
        context.setDatabaseEngine("POSTGRESQL");context.setDialect("POSTGRESQL");context.setDatabaseVersion("18.7");
        context.setDatabase("commerce_eval_test");context.setFactsSchema("evaluation_facts");context.setQuerySchema("evaluation_query");
        context.setSeedVersion("golden-pg-v1");context.setQueryContractVersion("PG-SQL-1");
        String model=context.getEmbeddingId()==null?"test":context.getEmbeddingId();
        int dimensions=context.getEmbeddingDimensions()==null?64:context.getEmbeddingDimensions();
        context.setKnowledgeSpace(com.commerce.dataagent.domain.dto.VectorSpace.create(model,dimensions,"eval_fixture","BUSINESS"));
        context.setSchemaSpace(com.commerce.dataagent.domain.dto.VectorSpace.create(model,dimensions,"eval_fixture","SCHEMA"));
        context.setKnowledgeSpaceId(context.getKnowledgeSpace().id());context.setSchemaSpaceId(context.getSchemaSpace().id());
    }
    public static final String BASE="jdbc:postgresql://127.0.0.1:15439/";
    public static final List<String> TABLES=List.of("accounts","categories","products","skus","customer_profiles","orders","order_items","order_events","order_refunds","payment_attempts","refund_attempts","order_shipments","order_status_history","inventory_movements");
    private static final Set<String> CREATED=new HashSet<>();
    private static final Map<String,String> FIXTURES=new HashMap<>();
    public static synchronized String preparedFixture(String key) throws Exception {
        if(!key.matches("(?:golden|coverage)-v1-[a-z-]+")) { throw new IllegalArgumentException("夹具名称无效。"); }
        if(FIXTURES.containsKey(key)) { return FIXTURES.get(key); }
        String database="commerce_eval_asset_"+UUID.randomUUID().toString().replace("-","").substring(0,16);
        create(database);
        try(Connection c=DriverManager.getConnection(BASE+database,"commerce_migrator","migration-test")) {
            ScriptUtils.executeSqlScript(c,new org.springframework.core.io.FileSystemResource(Path.of("../evaluation/postgresql-v1/fixtures/"+key+"-prepare.sql")));
        }
        FIXTURES.put(key,database);return database;
    }
    public static Connection admin(String db) throws SQLException { return DriverManager.getConnection(BASE+db,"eval_bootstrap","bootstrap-test"); }
    public static synchronized void create(String db) throws Exception {
        if(!db.matches("commerce_eval_[a-z0-9_]+")) { throw new IllegalArgumentException("测试目标无效。"); }
        if(CREATED.contains(db)) { return; }
        try(Connection c=admin("postgres");Statement s=c.createStatement()) { s.execute("CREATE DATABASE "+db); }
        String bootstrap=Files.readString(Path.of("../scripts/postgresql/001-bootstrap.sql"));
        StringBuilder sql=new StringBuilder();
        for(String line:bootstrap.split("\\R")) {
            if(line.startsWith("\\") || line.startsWith("CREATE ROLE ")) { continue; }
            sql.append(line.replace(":\"database\"","\""+db+"\"")).append('\n');
        }
        try(Connection c=admin(db)) { ScriptUtils.executeSqlScript(c,new ByteArrayResource(sql.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        // 评测隔离库只加载结构迁移，不加载 demo 专用 seed（避免与商城 V015 版本号冲突）。
        Flyway.configure().dataSource(BASE+db,"commerce_migrator","migration-test").defaultSchema("commerce").createSchemas(false)
                .locations("classpath:db/migration/postgresql").load().migrate();
        // 显式补入基础账户与演示商品种子，保证评测事实夹具的外键与既有断言一致。
        try (Connection c = admin(db); Statement s = c.createStatement()) {
            c.setAutoCommit(false);
            s.execute("SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation");
            s.execute(Files.readString(Path.of("../backend/src/main/resources/db/seed/postgresql/V004__demo_seed.sql")));
            c.commit();
        }
        CREATED.add(db);
    }
    public static void properties(DynamicPropertyRegistry registry,String db) throws Exception {
        create(db);registry.add("spring.datasource.url",()->BASE+db);
        registry.add("spring.datasource.username",()->"commerce_app");registry.add("spring.datasource.password",()->"app-test");
        registry.add("spring.flyway.enabled",()->false);
    }
    public static void facts(String db,String hash,boolean golden) throws Exception {
        try(Connection c=admin(db);Statement s=c.createStatement()) {
            c.setAutoCommit(false);
            for(String table:TABLES) { s.execute("CREATE TABLE evaluation_facts."+table+" (LIKE commerce."+table+" INCLUDING DEFAULTS)"); }
            s.execute("CREATE TABLE evaluation_facts.analytics_data_coverage (LIKE knowledge.analytics_data_coverage INCLUDING DEFAULTS)");
            s.execute("INSERT INTO evaluation_facts.analytics_data_coverage SELECT * FROM knowledge.analytics_data_coverage");
            if(golden) {
                ScriptUtils.executeSqlScript(c,new org.springframework.core.io.ClassPathResource("evaluation/postgresql/golden-v1-ledger.sql"));
            } else {
                for(String table:TABLES) { s.execute("INSERT INTO evaluation_facts."+table+" SELECT * FROM commerce."+table); }
            }
            String views=Files.readString(Path.of("../backend/src/main/resources/db/migration/postgresql/V002__query_views.sql"));
            for(String line:views.split("\\R")) {
                if(line.startsWith("CREATE VIEW ")) { s.execute(line.replace("analytics_query.","evaluation_query.").replace(" FROM commerce."," FROM evaluation_facts.")); }
            }
            s.execute("CREATE TABLE evaluation_facts.evaluation_dataset_manifest(singleton_id integer PRIMARY KEY,descriptor jsonb NOT NULL)");
            try(PreparedStatement p=c.prepareStatement("INSERT INTO evaluation_facts.evaluation_dataset_manifest VALUES(1,CAST(? AS jsonb))")) {
                p.setString(1,"{\"sha256\":\""+hash+"\",\"seedVersion\":\"golden-pg-v1\",\"dialect\":\"POSTGRESQL\"}");p.executeUpdate();
            }
            s.execute("ALTER TABLE evaluation_facts.accounts RENAME TO seed_accounts");
            s.execute("GRANT USAGE ON SCHEMA evaluation_facts,evaluation_query TO commerce_app");
            s.execute("GRANT SELECT ON ALL TABLES IN SCHEMA evaluation_facts TO commerce_app");
            s.execute("GRANT SELECT ON ALL TABLES IN SCHEMA evaluation_query TO commerce_app,commerce_eval_query,commerce_reference");
            s.execute("GRANT SELECT ON evaluation_facts.evaluation_dataset_manifest TO commerce_app");
            s.execute("REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON ALL TABLES IN SCHEMA evaluation_facts FROM commerce_facts,commerce_app");
            s.execute("UPDATE knowledge.schema_tables SET physical_schema='evaluation_query' WHERE version='PG-S1'");
            c.commit();
        }
    }
    public static void baseline(DynamicPropertyRegistry registry,String db,String hash) {
        baseline(registry,"test",db,hash);
    }
    public static void baseline(DynamicPropertyRegistry registry,String alias,String db,String hash) {
        String prefix="commerce.evaluation.baselines."+alias+".";
        registry.add(prefix+"metadata-url",()->BASE+db);registry.add(prefix+"metadata-username",()->"commerce_app");registry.add(prefix+"metadata-password",()->"app-test");
        registry.add(prefix+"query-url",()->BASE+db);registry.add(prefix+"query-username",()->"commerce_eval_query");registry.add(prefix+"query-password",()->"eval-query-test");
        registry.add(prefix+"reference-url",()->BASE+db);registry.add(prefix+"reference-username",()->"commerce_reference");registry.add(prefix+"reference-password",()->"reference-test");
        registry.add(prefix+"database",()->db);registry.add(prefix+"manifest-hash",()->hash);registry.add(prefix+"schema-version",()->"PG-S1");
    }
}
