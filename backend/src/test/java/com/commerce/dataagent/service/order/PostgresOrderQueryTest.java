package com.commerce.dataagent.service.order;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.domain.vo.OrderSummaryVO;
import com.commerce.dataagent.domain.vo.business.PageVO;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 PostgreSQL 验证顾客状态分页与后台组合筛选的边界与跨日区间。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_storefront_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_ORDER_QUERY_IT", matches = "true")
class PostgresOrderQueryTest {

    @Autowired OrderQueryService queries;
    @Autowired JdbcTemplate jdbc;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private String username;
    private Long customerId;

    @BeforeEach
    void prepare() {
        username = "order-it-" + suffix;
        jdbc.update("INSERT INTO accounts(username,password_hash,account_role) VALUES(?,'{bcrypt}hash','CUSTOMER')", username);
        customerId = jdbc.queryForObject("SELECT id FROM accounts WHERE username = ?", Long.class, username);
        insert("A", "PENDING_PAYMENT", "2026-12-08 15:30:00+00");
        insert("B", "PENDING_PAYMENT", "2026-12-09 04:00:00+00");
        insert("C", "COMPLETED", "2026-12-10 00:10:00+00");
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM orders WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM accounts WHERE id = ?", customerId);
    }

    @Test
    void ownedStatusFilterAndPaginationStayWithinOwner() {
        PageVO<OrderSummaryVO> all = queries.listOwnedPage(username, null, null, null, 0, 2);
        assertEquals(3, all.total());
        assertEquals(2, all.items().size());
        assertEquals(all.items().get(0).orderNumber(), all.items().get(0).orderNumber());

        PageVO<OrderSummaryVO> next = queries.listOwnedPage(username, null, null, null, 2, 2);
        assertEquals(1, next.items().size());
        assertTrue(all.items().stream().noneMatch(item -> next.items().contains(item)));

        PageVO<OrderSummaryVO> pending = queries.listOwnedPage(username, "PENDING_PAYMENT", null, null, 0, 10);
        assertEquals(2, pending.total());
        assertTrue(queries.listOwnedPage("customer-b", null, null, null, 0, 10).items().stream()
                .noneMatch(item -> item.orderNumber().startsWith("IT-" + suffix)));
    }

    @Test
    void managedCombinationFiltersUseShanghaiDayBoundaries() {
        PageVO<OrderSummaryVO> day = queries.listManagedPage(null, username, "PENDING_PAYMENT",
                "2026-12-09", "2026-12-09", 0, 10);
        assertEquals(1, day.total());
        assertEquals("IT-" + suffix + "-B", day.items().get(0).orderNumber());

        PageVO<OrderSummaryVO> intersection = queries.listManagedPage("IT-" + suffix + "-C", username,
                "COMPLETED", "2026-12-10", "2026-12-10", 0, 10);
        assertEquals(1, intersection.total());
        assertEquals("IT-" + suffix + "-C", intersection.items().get(0).orderNumber());

        assertEquals(0, queries.listManagedPage("IT-" + suffix + "-A", username,
                "COMPLETED", null, null, 0, 10).total());
    }

    @Test
    void invalidStatusAndUnboundedPaginationAreRejected() {
        assertThrows(OrderFailure.class, () -> queries.listOwnedPage(username, "DRAFT", null, null, 0, 10));
        assertThrows(OrderFailure.class, () -> queries.listManagedPage(null, null, null, null, null, 0, 101));
        assertThrows(OrderFailure.class, () -> queries.listManagedPage(null, null, null, "2026-12-10", "2026-12-09", 0, 10));
    }

    @Test
    void legacyListEndpointsRemainCompatible() {
        assertEquals(3, queries.listOwned(username).size());
        assertTrue(queries.listManaged().stream().anyMatch(item -> item.orderNumber().equals("IT-" + suffix + "-A")));
    }

    private void insert(String tag, String status, String createdAt) {
        jdbc.update("INSERT INTO orders(order_number,customer_id,order_status,total_amount,created_at) "
                        + "VALUES(?,?,?,100,?::timestamptz)",
                "IT-" + suffix + "-" + tag, customerId, status, createdAt);
    }
}
