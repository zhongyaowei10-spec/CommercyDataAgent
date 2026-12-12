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
    "spring.datasource.url=jdbc:mysql://127.0.0.1:13319/commerce?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
    "spring.datasource.username=commerce", "spring.datasource.password=commerce-test",
    "commerce.knowledge.poll-delay=600000"
})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_BUSINESS_IT", matches = "true")
@Transactional
class SqlCatalogTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean(name="knowledgeMilvusClient")
    io.milvus.client.MilvusServiceClient milvus;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.commerce.dataagent.service.sql.SqlCatalogService catalog;

    @Test
    void catalogContainsOnlyApprovedBusinessColumnsAndLiveBinding() {
        com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot snapshot=catalog.snapshot("V1");
        assertEquals("S1",snapshot.version());
        catalog.verifyPhysical(snapshot);
        assertTrue(snapshot.tables().get("q_orders").contains("total_amount"));
        assertFalse(snapshot.tables().get("q_orders").contains("phone"));
        assertFalse(snapshot.tables().get("q_customers").contains("password_hash"));
        assertFalse(snapshot.tables().containsKey("accounts"));
        assertTrue(snapshot.relations().size()>=10);
    }

    @Test
    void queryAccountCannotReadBaseTablesOrMutateViews() throws Exception {
        try (java.sql.Connection c=java.sql.DriverManager.getConnection("jdbc:mysql://127.0.0.1:13319/commerce_query","commerce_query","query-test"); java.sql.Statement st=c.createStatement()) {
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
    void catalogTypeDriftFailsClosedBeforeExecution() {
        jdbc.update("UPDATE schema_columns SET data_type='varchar(999)' WHERE version='S1' AND table_id='q_orders' AND physical_column='total_amount'");
        assertThrows(IllegalStateException.class,()->catalog.verifyPhysical(catalog.snapshot("V1")));
    }

    @Test
    void catalogTablesAndColumnsHaveComments() {
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name IN ('schema_releases','schema_tables','schema_columns','schema_relations','schema_release_bindings','analytics_data_coverage') AND column_comment=''",Integer.class));
        assertEquals(6,jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('schema_releases','schema_tables','schema_columns','schema_relations','schema_release_bindings','analytics_data_coverage') AND table_comment<>''",Integer.class));
    }
}
