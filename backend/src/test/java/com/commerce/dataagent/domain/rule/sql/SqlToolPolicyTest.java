package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SqlToolPolicyTest {
    private final SqlCatalogSnapshot catalog = new SqlCatalogSnapshot("s", "v", "db",
            Map.of("orders", Set.of("id")), List.of(), Map.of("orders", Map.of("id", "long")));
    private final SqlLoopState loop = new SqlLoopState();

    private SqlToolRequest business(String query, int k) {
        return new SqlToolRequest("a", SqlToolRequest.BUSINESS,
                new SqlToolRequest.Arguments(query, List.of("FIELD_DEFINITION"), k, null, null));
    }

    @Test
    void checksEntireBatchAndNormalizedKeys() {
        loop.setModelCallCount(1);
        SqlToolRequest first = business(" 实付 ", 5);
        SqlToolRequest second = new SqlToolRequest("b", SqlToolRequest.SCHEMA,
                new SqlToolRequest.Arguments(null, null, null, List.of("orders"), List.of("orders.id")));
        Set<String> keys = SqlToolPolicy.review(List.of(first, second), catalog, loop, Set.of());
        assertEquals(2, keys.size());
        for (SqlToolRequest bad : List.of(new SqlToolRequest("b","execute", second.arguments()),
                new SqlToolRequest("a", second.name(), second.arguments()),
                new SqlToolRequest("b", first.name(), first.arguments()),
                new SqlToolRequest("c", second.name(), new SqlToolRequest.Arguments(null, null, null,
                        List.of("orders"), List.of("orders.secret"))))) {
            assertThrows(IllegalArgumentException.class,
                    () -> SqlToolPolicy.review(List.of(first, bad), catalog, loop, Set.of()));
        }
        for (SqlToolRequest bad : List.of(business("实付", 5), business(" ", 1), business("x".repeat(201), 1),
                business("x", 6), business("x", 0))) {
            assertThrows(IllegalArgumentException.class, () -> SqlToolPolicy.review(List.of(bad), catalog, loop, keys));
        }
        loop.setPhase(SqlLoopState.Phase.AFTER_TOOL);
        assertThrows(IllegalArgumentException.class, () -> SqlToolPolicy.review(List.of(first), catalog, loop, Set.of()));
    }
}
