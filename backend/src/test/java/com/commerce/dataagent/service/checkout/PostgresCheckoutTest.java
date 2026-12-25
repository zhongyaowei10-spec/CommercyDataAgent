package com.commerce.dataagent.service.checkout;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.dto.customer.AddressRequest;
import com.commerce.dataagent.domain.dto.customer.RegisterRequest;
import com.commerce.dataagent.domain.dto.checkout.PreviewRequest;
import com.commerce.dataagent.domain.dto.checkout.SubmissionRequest;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.domain.vo.checkout.CheckoutPreviewVO;
import com.commerce.dataagent.exception.PreviewFailure;
import com.commerce.dataagent.service.cart.CartService;
import com.commerce.dataagent.service.customer.CustomerAccountService;
import com.commerce.dataagent.service.customer.CustomerAddressService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

/** 真实 PostgreSQL 验证限时预览、显式变价确认、幂等回放与同事务原子提交。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_storefront_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_CHECKOUT_IT", matches = "true")
class PostgresCheckoutTest {

    @Autowired CustomerAccountService accounts;
    @Autowired CustomerAddressService addressService;
    @Autowired CartService cart;
    @Autowired PreviewService previews;
    @Autowired CheckoutSubmissionService submissions;
    @Autowired JdbcTemplate jdbc;

    private String username;
    private long addressId;

    @BeforeEach
    void prepareCustomer() {
        jdbc.update("UPDATE skus SET unit_price = 129.00, stock_quantity = 20, reserved_quantity = 0 WHERE id = 1");
        jdbc.update("UPDATE skus SET unit_price = 60.00, stock_quantity = 20, reserved_quantity = 0 WHERE id = 2");
        username = "checkout-it-" + UUID.randomUUID().toString().substring(0, 8);
        accounts.register(new RegisterRequest(username, "Commerce123!", null, null));
        addressId = addressService.create(username, new AddressRequest(
                "张小橙", "13800138000", "深圳市南山区 1 号", true, null)).id();
    }

    @AfterEach
    void cleanup() {
        Long ownerId = jdbc.queryForObject("SELECT id FROM accounts WHERE username = ?", Long.class, username);
        if (ownerId != null) {
            jdbc.update("DELETE FROM checkout_submissions WHERE owner_id = ?", ownerId);
            jdbc.update("DELETE FROM checkout_previews WHERE owner_id = ?", ownerId);
            jdbc.update("DELETE FROM cart_items WHERE owner_id = ?", ownerId);
            jdbc.update("DELETE FROM order_status_history WHERE order_id IN "
                    + "(SELECT id FROM orders WHERE customer_id = ?)", ownerId);
            jdbc.update("DELETE FROM order_items WHERE order_id IN "
                    + "(SELECT id FROM orders WHERE customer_id = ?)", ownerId);
            jdbc.update("DELETE FROM inventory_movements WHERE order_id IN "
                    + "(SELECT id FROM orders WHERE customer_id = ?)", ownerId);
            jdbc.update("DELETE FROM orders WHERE customer_id = ?", ownerId);
            jdbc.update("DELETE FROM customer_addresses WHERE owner_id = ?", ownerId);
            jdbc.update("DELETE FROM customer_profiles WHERE customer_id = ?", ownerId);
            jdbc.update("DELETE FROM accounts WHERE id = ?", ownerId);
        }
        jdbc.update("UPDATE skus SET unit_price = 129.00, stock_quantity = 20, reserved_quantity = 0 WHERE id = 1");
        jdbc.update("UPDATE skus SET unit_price = 60.00, stock_quantity = 20, reserved_quantity = 0 WHERE id = 2");
    }

    @Test
    void preview318AndSubmitReservesThreeUnitsAndConsumesOnlySelectedCartItems() {
        cart.add(username, 1L, 2);
        cart.add(username, 2L, 1);

        CheckoutPreviewVO preview = previews.create(username, new PreviewRequest(addressId, false));
        assertEquals(new BigDecimal("318.00"), preview.totalAmount());
        assertEquals(BigDecimal.ZERO, preview.shippingFee());
        assertEquals(3, preview.items().stream().mapToInt(item -> item.quantity()).sum());
        assertEquals(20, stock(1));
        assertEquals(20, stock(2));

        OrderDetailVO order = submissions.create(username, new SubmissionRequest(preview.previewId(), "key-318"));

        assertEquals(new BigDecimal("318.00"), order.totalAmount());
        assertEquals("张小橙", order.address().recipient());
        assertEquals("深圳市南山区 1 号", order.address().street());
        assertTrue(cart.list(username).isEmpty());
        assertEquals(18, stock(1));
        assertEquals(19, stock(2));
        assertEquals(1, countOrders());
    }

    @Test
    void sameKeyReplayReturnsSameOrderWithoutSecondReservation() {
        cart.add(username, 1L, 2);
        cart.add(username, 2L, 1);
        long previewId = previews.create(username, new PreviewRequest(addressId, false)).previewId();

        OrderDetailVO first = submissions.create(username, new SubmissionRequest(previewId, "replay-key"));
        OrderDetailVO replay = submissions.create(username, new SubmissionRequest(previewId, "replay-key"));

        assertEquals(first.orderNumber(), replay.orderNumber());
        assertEquals(1, countOrders());
        assertEquals(18, stock(1));
        assertEquals(19, stock(2));
    }

    @Test
    void sameKeyWithDifferentPreviewIsRejected() {
        cart.add(username, 1L, 1);
        long firstPreview = previews.create(username, new PreviewRequest(addressId, false)).previewId();
        submissions.create(username, new SubmissionRequest(firstPreview, "conflict-key"));

        cart.add(username, 2L, 1);
        long secondPreview = previews.create(username, new PreviewRequest(addressId, false)).previewId();

        PreviewFailure failure = assertThrows(PreviewFailure.class,
                () -> submissions.create(username, new SubmissionRequest(secondPreview, "conflict-key")));
        assertEquals(409, failure.getStatusCode().value());
        assertEquals(1, countOrders());
    }

    @Test
    void priceChangeRequiresExplicitAcceptance() {
        cart.add(username, 1L, 2);
        cart.add(username, 2L, 1);
        jdbc.update("UPDATE skus SET unit_price = 139.00 WHERE id = 1");

        PreviewFailure changed = assertThrows(PreviewFailure.class,
                () -> previews.create(username, new PreviewRequest(addressId, false)));
        assertEquals(409, changed.getStatusCode().value());
        assertTrue(String.valueOf(changed.getBody().getProperties().get("priceChanges")).contains("139.00"));

        CheckoutPreviewVO accepted = previews.create(username, new PreviewRequest(addressId, true));
        assertEquals(new BigDecimal("338.00"), accepted.totalAmount());
        OrderDetailVO order = submissions.create(username, new SubmissionRequest(accepted.previewId(), "accept-key"));
        assertEquals(new BigDecimal("338.00"), order.totalAmount());
    }

    @Test
    void cartOrAddressOrExpiryChangesRejectSubmissionWithoutCreatingOrder() {
        cart.add(username, 1L, 2);
        CheckoutPreviewVO preview = previews.create(username, new PreviewRequest(addressId, false));

        cart.add(username, 1L, 1);
        assertEquals(409, assertThrows(PreviewFailure.class,
                () -> submissions.create(username, new SubmissionRequest(preview.previewId(), "cart-change")))
                .getStatusCode().value());
        assertEquals(0, countOrders());
        assertEquals(20, stock(1));

        cart.updateQuantity(username, cart.list(username).get(0).id(), 2, 2);
        addressService.update(username, addressId, new AddressRequest(
                "李四", "13800138000", "深圳市南山区 2 号", true, 1));
        assertEquals(409, assertThrows(PreviewFailure.class,
                () -> submissions.create(username, new SubmissionRequest(preview.previewId(), "addr-change")))
                .getStatusCode().value());
        assertEquals(0, countOrders());

        jdbc.update("UPDATE checkout_previews SET expires_at = CURRENT_TIMESTAMP(6) - INTERVAL '1 minute' WHERE id = ?",
                preview.previewId());
        assertEquals(409, assertThrows(PreviewFailure.class,
                () -> submissions.create(username, new SubmissionRequest(preview.previewId(), "expired")))
                .getStatusCode().value());
        assertEquals(0, countOrders());
    }

    @Test
    void unselectedCartItemsRemainAfterCheckout() {
        cart.add(username, 1L, 2);
        cart.add(username, 2L, 1);
        var items = cart.list(username);
        var unselected = items.stream().filter(item -> item.skuId() == 2).findFirst().orElseThrow();
        cart.updateSelected(username, unselected.id(), false, unselected.revision());

        CheckoutPreviewVO preview = previews.create(username, new PreviewRequest(addressId, false));
        assertEquals(new BigDecimal("258.00"), preview.totalAmount());
        submissions.create(username, new SubmissionRequest(preview.previewId(), "partial-key"));

        List<?> remaining = cart.list(username);
        assertEquals(1, remaining.size());
        assertEquals(2, ((com.commerce.dataagent.domain.vo.cart.CartItemVO) remaining.get(0)).skuId());
        assertEquals(20, stock(2));
    }

    @Test
    void concurrentSameKeySubmissionsCreateExactlyOneOrder() throws Exception {
        cart.add(username, 1L, 1);
        long previewId = previews.create(username, new PreviewRequest(addressId, false)).previewId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<OrderDetailVO> first = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                return submissions.create(username, new SubmissionRequest(previewId, "race-key"));
            });
            Future<OrderDetailVO> second = pool.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                return submissions.create(username, new SubmissionRequest(previewId, "race-key"));
            });
            start.countDown();
            assertEquals(first.get(30, TimeUnit.SECONDS).orderNumber(),
                    second.get(30, TimeUnit.SECONDS).orderNumber());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, countOrders());
        assertEquals(19, stock(1));
    }

    @Test
    void stockFailureRollsBackOrderCartAndReservation() {
        cart.add(username, 1L, 2);
        long previewId = previews.create(username, new PreviewRequest(addressId, false)).previewId();
        jdbc.update("UPDATE skus SET stock_quantity = reserved_quantity WHERE id = 1");

        assertThrows(PreviewFailure.class,
                () -> submissions.create(username, new SubmissionRequest(previewId, "rollback-key")));

        assertEquals(0, countOrders());
        assertEquals(1, cart.list(username).size());
        assertEquals(0, stock(1));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM checkout_submissions WHERE owner_id = "
                + "(SELECT id FROM accounts WHERE username = ?)", Integer.class, username));
    }

    private int stock(long skuId) {
        return jdbc.queryForObject("SELECT stock_quantity - reserved_quantity FROM skus WHERE id = ?",
                Integer.class, skuId);
    }

    private int countOrders() {
        return jdbc.queryForObject("SELECT count(*) FROM orders o JOIN accounts a ON a.id = o.customer_id "
                + "WHERE a.username = ?", Integer.class, username);
    }
}
