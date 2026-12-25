package com.commerce.dataagent.service.evaluation;

import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;

/** 独立PG角色、封存账本、随机数据库名和实际视图来源的风险专项回归。 */
@SpringBootTest(classes=com.commerce.dataagent.CommerceApplication.class,properties={"commerce.knowledge.poll-delay=600000","commerce.evaluation.runs.enabled=false"})
@ActiveProfiles({"demo","agent-model-test","knowledge-index-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_EVAL_IT",matches="true")
class PgBaselineIsolationTest {
    static final String ID=UUID.randomUUID().toString().replace("-","").substring(0,12);
    static final String CONTROL="commerce_eval_isolation_control_"+ID,A="commerce_eval_isolation_a_"+ID,B="commerce_eval_isolation_b_"+ID;
    static final String HASH="b".repeat(64);
    @Autowired EvaluationBaselineRegistryService registry;
    @Autowired com.commerce.dataagent.integration.evaluation.EvaluationRegistryProperties settings;
    @DynamicPropertySource static void configure(DynamicPropertyRegistry props) throws Exception {
        PgEvaluationTestSupport.properties(props,CONTROL);
        PgEvaluationTestSupport.create(A);PgEvaluationTestSupport.facts(A,HASH,true);
        PgEvaluationTestSupport.create(B);PgEvaluationTestSupport.facts(B,HASH,true);
        PgEvaluationTestSupport.baseline(props,"test",A,HASH);PgEvaluationTestSupport.baseline(props,"copy",B,HASH);
    }
    @BeforeEach void login() { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))); }
    @AfterEach void logout() { SecurityContextHolder.clearContext(); }
    @Test void rebuildingSameLedgerIgnoresDatabaseNamesAndOnlineWrites() throws Exception {
        String first=registry.register("test",HASH).get("dataHash");
        assertEquals(first,registry.register("copy",HASH).get("dataHash"));
        try(Connection c=PgEvaluationTestSupport.admin(CONTROL);Statement s=c.createStatement()) { s.executeUpdate("UPDATE commerce.skus SET unit_price=unit_price+1 WHERE id=1"); }
        assertEquals(first,registry.register("test",HASH).get("dataHash"));
    }
    @Test void realReadRolesCannotReadFactsControlOrWrite() throws Exception {
        for(String role:List.of("commerce_eval_query","commerce_reference")) {
            String password=role.equals("commerce_reference")?"reference-test":"eval-query-test";
            try(Connection c=DriverManager.getConnection(PgEvaluationTestSupport.BASE+A,role,password);Statement s=c.createStatement()) {
                assertTrue(s.executeQuery("SELECT amount FROM evaluation_query.q_order_events LIMIT 1").next());
                for(String sql:List.of("SELECT amount FROM evaluation_facts.order_events","SELECT id FROM evaluation.evaluation_cases","SELECT id FROM commerce.accounts","SELECT amount FROM analytics_query.q_order_events","UPDATE evaluation_query.q_order_events SET amount=0")) {
                    assertThrows(SQLException.class,()->s.execute(sql));
                }
            }
        }
        try(Connection c=DriverManager.getConnection(PgEvaluationTestSupport.BASE+A,"commerce_facts","facts-test");Statement s=c.createStatement()) {
            assertThrows(SQLException.class,()->s.executeUpdate("UPDATE evaluation_facts.order_events SET amount=0"));
        }
    }
    @Test void sourceAndChangedFactsCannotBeReregisteredAsSameBaseline() throws Exception {
        registry.register("test",HASH);
        settings.getBaselines().get("test").setDatabase(CONTROL);
        try { assertThrows(IllegalStateException.class,()->registry.register("test",HASH)); }
        finally { settings.getBaselines().get("test").setDatabase(A); }
        try(Connection c=PgEvaluationTestSupport.admin(A);Statement s=c.createStatement()) {
            s.executeUpdate("UPDATE evaluation_facts.order_events SET amount=amount+1 WHERE event_type='PAYMENT'");
            try { assertThrows(IllegalStateException.class,()->registry.register("test",HASH)); }
            finally { s.executeUpdate("UPDATE evaluation_facts.order_events SET amount=amount-1 WHERE event_type='PAYMENT'"); }
        }
    }
    @Test void catalogRejectsViewRedirectedToOnlineBusiness() throws Exception {
        try(Connection c=PgEvaluationTestSupport.admin(A);Statement s=c.createStatement()) {
            ResultSet row=s.executeQuery("SELECT pg_get_viewdef('evaluation_query.q_orders'::regclass,true)");row.next();String original=row.getString(1);row.close();
            s.execute("CREATE OR REPLACE VIEW evaluation_query.q_orders AS "+original.replace("evaluation_facts.orders","commerce.orders"));
            try { assertThrows(IllegalArgumentException.class,()->registry.register("test",HASH)); }
            finally { s.execute("CREATE OR REPLACE VIEW evaluation_query.q_orders AS "+original); }
        }
    }
}
