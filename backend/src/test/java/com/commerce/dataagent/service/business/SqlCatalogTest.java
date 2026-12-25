package com.commerce.dataagent.service.business;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.exception.OrderFailure;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = CommerceApplication.class, properties = {
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_agent_test",
    "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
    "commerce.knowledge.poll-delay=600000"
})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_AGENT_IT", matches = "true")
@Transactional
class SqlCatalogTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired com.commerce.dataagent.service.sql.SqlCatalogService catalog;

    @Test
    void catalogContainsOnlyApprovedBusinessColumnsAndLiveBinding() {
        com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot snapshot=catalog.snapshot("V1");
        assertEquals("PG-S1",snapshot.version());
        assertEquals("commerce_agent_test",snapshot.database());
        assertEquals("POSTGRESQL",snapshot.dialect());
        assertEquals("PG-SQL-1",snapshot.queryContractVersion());
        assertEquals("UTC",jdbc.queryForObject("SHOW TimeZone",String.class));
        catalog.verifyPhysical(snapshot);
        assertTrue(snapshot.tables().get("q_orders").contains("total_amount"));
        assertFalse(snapshot.tables().get("q_orders").contains("phone"));
        assertFalse(snapshot.tables().get("q_customers").contains("password_hash"));
        assertFalse(snapshot.tables().containsKey("accounts"));
        assertTrue(snapshot.relations().size()>=10);
        assertEquals(snapshot.database(),catalog.project(snapshot,java.util.Map.of("q_orders",java.util.Set.of("id"))).database());
    }

    @Test
    void queryAccountCannotReadBaseTablesOrMutateViews() throws Exception {
        try (java.sql.Connection c=java.sql.DriverManager.getConnection("jdbc:postgresql://127.0.0.1:15439/commerce_agent_test","commerce_query","query-test"); java.sql.Statement st=c.createStatement()) {
            assertTrue(st.executeQuery("SELECT id,total_amount FROM q_orders LIMIT 1").next());
            assertThrows(java.sql.SQLException.class,()->st.executeQuery("SELECT phone FROM commerce.orders"));
            assertThrows(java.sql.SQLException.class,()->st.executeUpdate("UPDATE q_orders SET total_amount=1"));
            assertThrows(java.sql.SQLException.class,()->st.executeQuery("SELECT phone FROM q_orders"));
        }
    }

    @Test
    void unboundReleaseFailsClosed() {
        assertThrows(IllegalStateException.class,()->catalog.snapshot("missing-release"));
    }

    @Test
    void anotherDatabaseBindingCannotMasqueradeAsSameSchema() {
        jdbc.update("UPDATE knowledge.schema_releases SET database_name='another_database' WHERE version='PG-S1'");
        assertThrows(IllegalStateException.class,()->catalog.snapshot("V1"));
    }

    @Test
    void catalogTypeDriftFailsClosedBeforeExecution() {
        jdbc.update("UPDATE schema_columns SET data_type='varchar(999)' WHERE version='PG-S1' AND table_id='q_orders' AND physical_column='total_amount'");
        assertThrows(IllegalStateException.class,()->catalog.verifyPhysical(catalog.snapshot("V1")));
    }

    @Test
    void catalogTablesAndColumnsHaveComments() {
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM pg_attribute a JOIN pg_class c ON c.oid=a.attrelid JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname='knowledge' AND c.relname IN ('schema_releases','schema_tables','schema_columns','schema_relations','schema_release_bindings','analytics_data_coverage') AND a.attnum>0 AND NOT a.attisdropped AND coalesce(col_description(c.oid,a.attnum),'')=''",Integer.class));
        assertEquals(6,jdbc.queryForObject("SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname='knowledge' AND c.relname IN ('schema_releases','schema_tables','schema_columns','schema_relations','schema_release_bindings','analytics_data_coverage') AND obj_description(c.oid)<>''",Integer.class));
    }
}
