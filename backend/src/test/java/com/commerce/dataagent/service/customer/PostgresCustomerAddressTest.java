package com.commerce.dataagent.service.customer;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.dto.customer.AddressRequest;
import com.commerce.dataagent.domain.dto.customer.RegisterRequest;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.domain.vo.customer.CustomerAddressVO;
import com.commerce.dataagent.exception.CustomerFailure;
import com.commerce.dataagent.service.order.CheckoutService;
import com.commerce.dataagent.service.order.OrderQueryService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 使用真实 PostgreSQL 验证地址簿落库、归属、数量上限、默认唯一与并发规则。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_storefront_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_STOREFRONT_IT", matches = "true")
class PostgresCustomerAddressTest {

    @Autowired CustomerAccountService accounts;
    @Autowired CustomerAddressService addresses;
    @Autowired CheckoutService checkout;
    @Autowired OrderQueryService orderQueries;
    @Autowired JdbcTemplate jdbc;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private String owner;
    private String other;
    private final List<String> createdOrderNumbers = new ArrayList<>();
    private final Map<Long, Integer> reservedBefore = new HashMap<>();

    @BeforeEach
    void registerCustomers() {
        owner = "addr-a-" + suffix;
        other = "addr-b-" + suffix;
        accounts.register(new RegisterRequest(owner, "Commerce123!", null, null));
        accounts.register(new RegisterRequest(other, "Commerce123!", null, null));
    }

    @AfterEach
    void cleanup() {
        for (String orderNumber : createdOrderNumbers) {
            Long orderId = jdbc.queryForObject("SELECT id FROM commerce.orders WHERE order_number = ?",
                    Long.class, orderNumber);
            if (orderId == null) {
                continue;
            }
            jdbc.update("DELETE FROM commerce.inventory_movements WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM commerce.order_events WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM commerce.order_status_history WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM commerce.payment_attempts WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM commerce.order_items WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM commerce.order_shipments WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM commerce.order_refunds WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM commerce.orders WHERE id = ?", orderId);
        }
        createdOrderNumbers.clear();
        for (Map.Entry<Long, Integer> entry : reservedBefore.entrySet()) {
            jdbc.update("UPDATE commerce.skus SET reserved_quantity = ? WHERE id = ?",
                    entry.getValue(), entry.getKey());
        }
        reservedBefore.clear();
        for (String username : List.of(owner, other)) {
            jdbc.update("DELETE FROM commerce.customer_addresses WHERE owner_id IN "
                    + "(SELECT id FROM commerce.accounts WHERE username = ?)", username);
            jdbc.update("DELETE FROM commerce.customer_profiles WHERE customer_id IN "
                    + "(SELECT id FROM commerce.accounts WHERE username = ?)", username);
            jdbc.update("DELETE FROM commerce.accounts WHERE username = ?", username);
        }
    }

    @Test
    void firstAddressIsDefaultAndSecondKeepsExistingDefault() {
        CustomerAddressVO first = create(owner, "深圳市南山区 1 号", false);
        CustomerAddressVO second = create(owner, "深圳市南山区 2 号", false);

        assertTrue(first.isDefault());
        assertFalse(second.isDefault());
        assertEquals(1, defaultCount(owner));

        List<CustomerAddressVO> list = addresses.list(owner);
        assertEquals(2, list.size());
        assertEquals("张小橙", list.get(0).recipient());
        assertEquals("13800138000", list.get(0).phone());
    }

    @Test
    void settingDefaultReplacesPreviousDefaultAndDatabaseRejectsASecondDefault() {
        CustomerAddressVO first = create(owner, "深圳市南山区 1 号", false);
        CustomerAddressVO second = create(owner, "深圳市南山区 2 号", false);

        CustomerAddressVO updated = addresses.setDefault(owner, second.id());

        assertTrue(updated.isDefault());
        assertEquals(second.revision(), updated.revision());
        assertEquals(1, defaultCount(owner));
        assertFalse(addresses.list(owner).stream().filter(item -> item.id() == first.id()).findFirst()
                .orElseThrow().isDefault());

        Long ownerId = jdbc.queryForObject("SELECT id FROM commerce.accounts WHERE username = ?", Long.class, owner);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO commerce.customer_addresses(owner_id, recipient, phone, street, is_default) "
                        + "VALUES (?, '他人', '13800138000', '深圳市', TRUE)", ownerId));
    }

    @Test
    void editingBumpsRevisionAndStaleRevisionIsRejected() {
        CustomerAddressVO created = create(owner, "深圳市南山区 1 号", false);

        CustomerAddressVO updated = addresses.update(owner, created.id(),
                new AddressRequest("李四", "13900139000", "深圳市福田区 8 号", null, created.revision()));

        assertEquals("李四", updated.recipient());
        assertEquals(created.revision() + 1, updated.revision());
        CustomerFailure conflict = assertThrows(CustomerFailure.class, () -> addresses.update(owner, created.id(),
                new AddressRequest("王五", "13900139000", "深圳市福田区 9 号", null, created.revision())));
        assertEquals(409, conflict.getStatusCode().value());
    }

    @Test
    void anotherCustomersAddressIsInvisibleAndUnwritable() {
        CustomerAddressVO created = create(owner, "深圳市南山区 1 号", false);

        assertEquals(0, addresses.list(other).size());
        assertThrows(CustomerFailure.class, () -> addresses.update(other, created.id(),
                new AddressRequest("李四", "13900139000", "深圳市福田区 8 号", null, created.revision())));
        assertThrows(CustomerFailure.class, () -> addresses.setDefault(other, created.id()));
        assertThrows(CustomerFailure.class, () -> addresses.delete(other, created.id(), created.revision()));
        assertEquals(1, addresses.list(owner).size());
    }

    @Test
    void deletingDefaultReselectsFirstRemainingAndLastDeleteLeavesNoDefault() {
        CustomerAddressVO first = create(owner, "深圳市南山区 1 号", false);
        CustomerAddressVO second = create(owner, "深圳市南山区 2 号", false);

        addresses.delete(owner, first.id(), first.revision());

        List<CustomerAddressVO> remaining = addresses.list(owner);
        assertEquals(1, remaining.size());
        assertTrue(remaining.get(0).isDefault());
        assertEquals(second.id(), remaining.get(0).id());

        addresses.delete(owner, second.id(), remaining.get(0).revision());

        assertEquals(0, addresses.list(owner).size());
        assertEquals(0, defaultCount(owner));
    }

    @Test
    void addressCountIsCappedAtTwenty() {
        for (int index = 0; index < 20; index++) {
            create(owner, "深圳市南山区 " + index + " 号", false);
        }

        CustomerFailure conflict = assertThrows(CustomerFailure.class,
                () -> create(owner, "深圳市南山区 21 号", false));

        assertEquals(409, conflict.getStatusCode().value());
        assertEquals(20, addresses.list(owner).size());
    }

    @Test
    void invalidPhoneIsRejectedBeforePersisting() {
        assertThrows(CustomerFailure.class, () -> addresses.create(owner,
                new AddressRequest("张小橙", "1380013800a", "深圳市南山区 1 号", null, null)));
        assertEquals(0, addresses.list(owner).size());
    }

    @Test
    void concurrentDefaultSwitchesLeaveExactlyOneDefault() throws Exception {
        CustomerAddressVO first = create(owner, "深圳市南山区 1 号", false);
        CustomerAddressVO second = create(owner, "深圳市南山区 2 号", false);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<?> firstRun = pool.submit(() -> {
                awaitQuietly(start);
                addresses.setDefault(owner, first.id());
            });
            Future<?> secondRun = pool.submit(() -> {
                awaitQuietly(start);
                addresses.setDefault(owner, second.id());
            });
            start.countDown();
            firstRun.get(30, TimeUnit.SECONDS);
            secondRun.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, defaultCount(owner));

        CustomerAddressVO currentDefault = addresses.list(owner).stream()
                .filter(CustomerAddressVO::isDefault).findFirst().orElseThrow();
        addresses.delete(owner, currentDefault.id(), currentDefault.revision());

        assertEquals(1, defaultCount(owner));
        assertEquals(1, addresses.list(owner).size());
    }

    @Test
    void editingAndDeletingAddressKeepsHistoricalOrderSnapshot() {
        CustomerAddressVO address = create(owner, "深圳市南山区 1 号", false);
        Long skuId = jdbc.queryForObject("""
                SELECT s.id FROM commerce.skus s
                JOIN commerce.products p ON p.id = s.product_id
                JOIN commerce.categories c ON c.id = s.category_id
                WHERE s.status = 'ACTIVE' AND p.status = 'ACTIVE' AND c.active
                  AND s.stock_quantity > s.reserved_quantity
                ORDER BY s.id LIMIT 1
                """, Long.class);
        assertNotNull(skuId, "测试库需要至少一个可下单的 SKU");
        BigDecimal unitPrice = jdbc.queryForObject("SELECT unit_price FROM commerce.skus WHERE id = ?",
                BigDecimal.class, skuId);
        reservedBefore.put(skuId, jdbc.queryForObject(
                "SELECT reserved_quantity FROM commerce.skus WHERE id = ?", Integer.class, skuId));

        OrderDetailVO placed = checkout.create(owner, new CheckoutRequest(
                List.of(new CheckoutRequest.RequestedItem(skuId, 1, unitPrice)),
                new AddressDTO(address.recipient(), address.phone(), address.street())));
        createdOrderNumbers.add(placed.orderNumber());

        assertEquals("张小橙", placed.address().recipient());
        assertEquals("13800138000", placed.address().phone());
        assertEquals("深圳市南山区 1 号", placed.address().street());

        addresses.update(owner, address.id(),
                new AddressRequest("李四", "13900139000", "深圳市福田区 8 号", null, address.revision()));
        addresses.delete(owner, address.id(), address.revision() + 1);

        assertEquals(0, addresses.list(owner).size());
        OrderDetailVO historical = orderQueries.owned(placed.orderNumber(), owner);
        assertEquals("张小橙", historical.address().recipient());
        assertEquals("13800138000", historical.address().phone());
        assertEquals("深圳市南山区 1 号", historical.address().street());
        assertEquals(unitPrice, historical.totalAmount());
    }

    private CustomerAddressVO create(String username, String street, boolean isDefault) {
        return addresses.create(username, new AddressRequest("张小橙", "13800138000", street, isDefault, null));
    }

    private int defaultCount(String username) {
        return jdbc.queryForObject("SELECT count(*) FROM commerce.customer_addresses a "
                + "JOIN commerce.accounts o ON o.id = a.owner_id WHERE o.username = ? AND a.is_default",
                Integer.class, username);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
