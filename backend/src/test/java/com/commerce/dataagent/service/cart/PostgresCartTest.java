package com.commerce.dataagent.service.cart;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.vo.cart.CartItemVO;
import com.commerce.dataagent.exception.CartFailure;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 PostgreSQL 验证购物车持久化、归属、合并、修订与失效提示。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_storefront_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_CART_IT", matches = "true")
class PostgresCartTest {

    @Autowired CartService cart;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM cart_items WHERE owner_id IN "
                + "(SELECT id FROM accounts WHERE username IN ('customer-a', 'customer-b'))");
        jdbc.update("UPDATE skus SET unit_price = 129.00, stock_quantity = 20 WHERE id = 1");
    }

    @Test
    void addMergeSelectAndRestoreAcrossSessions() {
        CartItemVO first = cart.add("customer-a", 1L, 2);
        CartItemVO second = cart.add("customer-a", 2L, 1);
        assertEquals(2, cart.list("customer-a").size());
        assertNull(first.issue());

        CartItemVO merged = cart.add("customer-a", 1L, 1);
        assertEquals(first.id(), merged.id());
        assertEquals(3, merged.quantity());

        CartItemVO unselected = cart.updateSelected("customer-a", second.id(), false, second.revision());
        assertEquals(second.revision() + 1, unselected.revision());
        assertEquals(false, unselected.selected());

        List<CartItemVO> restored = cart.list("customer-a");
        assertEquals(2, restored.size());
        assertEquals(3, restored.get(0).quantity());
        assertEquals(false, restored.get(1).selected());
    }

    @Test
    void anotherCustomerCannotSeeOrModifyItems() {
        CartItemVO item = cart.add("customer-a", 1L, 2);

        assertTrue(cart.list("customer-b").isEmpty());
        assertThrows(CartFailure.class, () -> cart.updateQuantity("customer-b", item.id(), 3, item.revision()));
        assertThrows(CartFailure.class, () -> cart.updateSelected("customer-b", item.id(), false, item.revision()));
        assertThrows(CartFailure.class, () -> cart.delete("customer-b", item.id(), item.revision()));
    }

    @Test
    void staleRevisionAndInvalidQuantityAreRejected() {
        CartItemVO item = cart.add("customer-a", 1L, 2);

        assertThrows(CartFailure.class, () -> cart.add("customer-a", 1L, 0));
        assertThrows(CartFailure.class, () -> cart.updateQuantity("customer-a", item.id(), 3, item.revision() + 1));
        assertThrows(CartFailure.class, () -> cart.delete("customer-a", item.id(), item.revision() + 1));

        cart.delete("customer-a", item.id(), item.revision());
        assertTrue(cart.list("customer-a").isEmpty());
    }

    @Test
    void priceChangeAndOutOfStockAreFlaggedWithoutChangingConfirmedPrice() {
        CartItemVO item = cart.add("customer-a", 1L, 2);
        jdbc.update("UPDATE skus SET unit_price = 139.00 WHERE id = 1");

        CartItemVO changed = cart.list("customer-a").get(0);
        assertEquals("PRICE_CHANGED", changed.issue());
        assertEquals(item.confirmedUnitPrice(), changed.confirmedUnitPrice());

        jdbc.update("UPDATE skus SET stock_quantity = reserved_quantity WHERE id = 1");
        assertEquals("OUT_OF_STOCK", cart.list("customer-a").get(0).issue());
    }

    @Test
    void concurrentAddsOfSameSkuMergeIntoOneRow() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<?> first = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                cart.add("customer-a", 1L, 2);
                return null;
            });
            Future<?> second = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                cart.add("customer-a", 1L, 3);
                return null;
            });
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        List<CartItemVO> rows = cart.list("customer-a");
        assertEquals(1, rows.size());
        assertEquals(5, rows.get(0).quantity());
    }
}
