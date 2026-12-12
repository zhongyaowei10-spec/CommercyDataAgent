package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot;
import com.commerce.dataagent.domain.dto.sql.SqlRelation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SqlPolicyTest {
    private final SqlCatalogSnapshot catalog=new SqlCatalogSnapshot("S1","V1","commerce_query",Map.of(
        "q_orders",Set.of("id","customer_id","total_amount","created_at","order_status"),
        "q_order_items",Set.of("order_id","sku_id","quantity","unit_price")),
        List.of(new SqlRelation("q_order_items",List.of("order_id"),"q_orders",List.of("id"),"N:1")),Map.of());
    private final SqlPolicy policy=new SqlPolicy();

    @Test void acceptsAuthorizedJoinAndBoundValue() {
        assertNotNull(policy.validate("SELECT o.id,SUM(i.quantity) AS qty FROM q_orders o JOIN q_order_items i ON i.order_id=o.id WHERE o.order_status=? GROUP BY o.id ORDER BY qty DESC",catalog,List.of("PAID")));
    }
    @Test void acceptsDerivedAndCorrelatedScopes() {
        assertNotNull(policy.validate("WITH x AS (SELECT id,total_amount FROM q_orders) SELECT x.id FROM x WHERE EXISTS (SELECT i.order_id FROM q_order_items i WHERE i.order_id=x.id)",catalog,List.of()));
    }
    @Test void acceptsUnionAndWindow() {
        assertNotNull(policy.validate("SELECT id,ROW_NUMBER() OVER (ORDER BY id) AS n FROM q_orders UNION ALL SELECT id,1 AS n FROM q_orders",catalog,List.of()));
    }
    @Test void rejectsWritesHiddenReadsAndUnsupportedFunctions() {
        for (String sql:List.of("DELETE FROM q_orders", "SELECT id FROM q_orders; DELETE FROM q_orders",
                "SELECT password_hash FROM accounts", "SELECT id FROM q_orders WHERE EXISTS(SELECT phone FROM commerce.orders)",
                "WITH x AS (SELECT user FROM mysql.user) SELECT user FROM x", "SELECT SLEEP(1) FROM q_orders",
                "SELECT LOAD_FILE(?) FROM q_orders", "SELECT id INTO OUTFILE 'x' FROM q_orders", "SELECT id FROM q_orders FOR UPDATE",
                "SELECT @@version FROM q_orders", "SELECT id FROM q_orders /* unsafe */", "SELECT id FROM q_orders UNION ALL SELECT id FROM accounts")) {
            assertThrows(IllegalArgumentException.class,()->policy.validate(sql,catalog,List.of()),sql);
        }
    }
    @Test void rejectsUnknownAmbiguousColumnsAndCartesianJoins() {
        for (String sql:List.of("SELECT phone FROM q_orders", "SELECT o.phone FROM q_orders o", "SELECT o.id FROM q_orders o,q_order_items i",
                "SELECT o.id FROM q_orders o JOIN q_order_items i ON 1=1", "SELECT o.id FROM q_orders o JOIN q_order_items i ON i.sku_id=o.id", "SELECT * FROM q_orders")) {
            assertThrows(IllegalArgumentException.class,()->policy.validate(sql,catalog,List.of()),sql);
        }
    }
    @Test void rejectsJoinThatOnlyMentionsPreviouslyJoinedAliases() {
        assertThrows(IllegalArgumentException.class,()->policy.validate("SELECT o.id FROM q_orders o JOIN q_order_items i ON i.order_id=o.id JOIN q_orders duplicate ON i.order_id=o.id",catalog,List.of()));
    }
    @Test void rejectsCrossServerQualifiedNames() {
        assertThrows(IllegalArgumentException.class,()->policy.validate("SELECT id FROM other.commerce_query.q_orders",catalog,List.of()));
    }
    @Test void checksParameterCountAndBindsInjectionAsData() {
        String sql="SELECT id FROM q_orders WHERE order_status=?";
        assertThrows(IllegalArgumentException.class,()->policy.validate(sql,catalog,List.of()));
        assertNotNull(policy.validate(sql,catalog,List.of("';DELETE FROM orders;--")));
    }
}
