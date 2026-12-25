package com.commerce.dataagent.service.business;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.dto.business.CatalogRequest;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.integration.payment.SimulatedFundsGateway;
import com.commerce.dataagent.service.order.CheckoutService;
import com.commerce.dataagent.service.order.OrderLifecycleService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 无测试外层事务，验证真实提交和并发；只清理本用例创建的 SKU 及关联订单。 */
@SpringBootTest(classes=CommerceApplication.class,properties={
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_business_test",
    "spring.datasource.username=commerce_app","spring.datasource.password=app-test",
    "commerce.orders.expiry-enabled=false","commerce.knowledge.poll-delay=600000"
})
@ActiveProfiles({"demo","agent-model-test","knowledge-index-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_BUSINESS_IT",matches="true")
class CommerceConcurrencyTest {
    @MockitoBean SimulatedFundsGateway funds;
    @Autowired CatalogService catalog;
    @Autowired InventoryService inventory;
    @Autowired CheckoutService checkout;
    @Autowired OrderLifecycleService lifecycle;
    @Autowired JdbcTemplate jdbc;
    private long sku;

    @BeforeEach void fixture() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            "operator-a","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        CatalogRequest r=new CatalogRequest();r.setCode("RACE-"+UUID.randomUUID());r.setName("并发测试规格");
        r.setProductId(1L);r.setUnitPrice(BigDecimal.ONE);
        // 编码上限40字符。
        r.setCode(r.getCode().substring(0,40));
        sku=catalog.saveSku(null,r);inventory.adjust(sku,1,"REPLENISH","测试期初","race-stock");
        when(funds.succeeds(anyString())).thenReturn(true);
    }

    @AfterEach void cleanup() {
        if(sku>0) {
            List<Long> orders=jdbc.queryForList("SELECT order_id FROM order_items WHERE sku_id=?",Long.class,sku);
            for(Long order:orders) {
                jdbc.update("DELETE FROM refund_attempts WHERE order_id=?",order);
                jdbc.update("DELETE FROM payment_attempts WHERE order_id=?",order);
                jdbc.update("DELETE FROM order_status_history WHERE order_id=?",order);
                jdbc.update("DELETE FROM inventory_movements WHERE order_id=?",order);
                jdbc.update("DELETE FROM orders WHERE id=?",order);
            }
            jdbc.update("DELETE FROM inventory_movements WHERE sku_id=?",sku);
            jdbc.update("DELETE FROM skus WHERE id=?",sku);
        }
        SecurityContextHolder.clearContext();
    }

    private String create() {
        return checkout.create("customer-a",new CheckoutRequest(List.of(new CheckoutRequest.RequestedItem(sku,1,BigDecimal.ONE)),
            new AddressDTO("测试","123","测试地址"))).orderNumber();
    }

    @Test void exactlyOneBuyerCanReserveTheLastUnit() throws Exception {
        CountDownLatch ready=new CountDownLatch(2);CountDownLatch start=new CountDownLatch(1);
        try(java.util.concurrent.ExecutorService executor=Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> buyer=()->{
                ready.countDown();assertTrue(start.await(5,TimeUnit.SECONDS));
                try { create();return true; } catch(OrderFailure expected) { return false; }
            };
            Future<Boolean> first=executor.submit(buyer);Future<Boolean> second=executor.submit(buyer);
            assertTrue(ready.await(5,TimeUnit.SECONDS));start.countDown();
            assertEquals(1,(first.get(10,TimeUnit.SECONDS)?1:0)+(second.get(10,TimeUnit.SECONDS)?1:0));
        }
        assertEquals(1,jdbc.queryForObject("SELECT reserved_quantity FROM skus WHERE id=?",Integer.class,sku));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE sku_id=? AND movement_type='RESERVE'",Integer.class,sku));
    }

    @Test void failedPaymentCommitsBeforeWrapperThrowsAndSameKeyDoesNotRetryGateway() {
        String number=create();when(funds.succeeds("PAYMENT")).thenReturn(false,true);
        assertThrows(OrderFailure.class,()->lifecycle.pay(number,"customer-a","committed-failure"));
        assertThrows(OrderFailure.class,()->lifecycle.pay(number,"customer-a","committed-failure"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts a JOIN orders o ON o.id=a.order_id WHERE o.order_number=? AND a.status='FAILED'",Integer.class,number));
        verify(funds,times(1)).succeeds("PAYMENT");
        lifecycle.pay(number,"customer-a","explicit-retry");lifecycle.pay(number,"customer-a","explicit-retry");
        assertEquals(0,jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=?",Integer.class,sku));
        assertEquals(0,jdbc.queryForObject("SELECT reserved_quantity FROM skus WHERE id=?",Integer.class,sku));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE sku_id=? AND movement_type='PAYMENT_DEDUCT'",Integer.class,sku));
        verify(funds,times(2)).succeeds("PAYMENT");
    }

    @Test void timeoutCloseIsIdempotentAndKeepsSoldSnapshots() {
        String number=create();
        jdbc.update("UPDATE orders SET payment_expires_at=CURRENT_TIMESTAMP(6) - INTERVAL '1 second' WHERE order_number=?",number);
        lifecycle.closeExpired(number);lifecycle.closeExpired(number);
        assertEquals("TIMEOUT",jdbc.queryForObject("SELECT close_reason FROM orders WHERE order_number=?",String.class,number));
        assertEquals(0,jdbc.queryForObject("SELECT reserved_quantity FROM skus WHERE id=?",Integer.class,sku));
        jdbc.update("UPDATE skus SET name='新名称',unit_price=9 WHERE id=?",sku);
        assertEquals(0,BigDecimal.ONE.compareTo(jdbc.queryForObject("SELECT i.unit_price FROM order_items i JOIN orders o ON o.id=i.order_id WHERE o.order_number=?",BigDecimal.class,number)));
    }

    @Test
    void parallelPaymentCallbacksWriteOnlyOneSuccessAndDeduction() throws Exception {
        String number = create();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (java.util.concurrent.ExecutorService executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> callback = () -> {
                ready.countDown();
                assertTrue(start.await(5, TimeUnit.SECONDS));
                lifecycle.pay(number, "customer-a", "callback-" + Thread.currentThread().threadId());
                return true;
            };
            Future<Boolean> first = executor.submit(callback);
            Future<Boolean> second = executor.submit(callback);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertTrue(first.get(10, TimeUnit.SECONDS));
            assertTrue(second.get(10, TimeUnit.SECONDS));
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM order_events e JOIN orders o ON o.id=e.order_id WHERE o.order_number=? AND e.event_type='PAYMENT'", Integer.class, number));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM inventory_movements WHERE sku_id=? AND movement_type='PAYMENT_DEDUCT'", Integer.class, sku));
        assertEquals(0, jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=?", Integer.class, sku));
        verify(funds, times(1)).succeeds("PAYMENT");
    }

    @Test
    void failedSnapshotInsertRollsBackOrderReservationAndHistory() throws Exception {
        int before = jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class);
        // 在本轮隔离库注入真实约束失败，验证已预占库存后的整个下单事务回滚。
        try (java.sql.Connection owner = java.sql.DriverManager.getConnection(
                "jdbc:postgresql://127.0.0.1:15439/commerce_business_test", "commerce_migrator", "migration-test");
                java.sql.Statement ddl = owner.createStatement()) {
            ddl.execute("ALTER TABLE commerce.order_items ADD CONSTRAINT pg_test_snapshot_failure CHECK(sku_id<>" + sku + ") NOT VALID");
            try {
                assertThrows(org.springframework.dao.DataIntegrityViolationException.class, this::create);
                assertEquals(before, jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class));
                assertEquals(0, jdbc.queryForObject("SELECT reserved_quantity FROM skus WHERE id=?", Integer.class, sku));
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM inventory_movements WHERE sku_id=? AND movement_type='RESERVE'", Integer.class, sku));
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM order_status_history h LEFT JOIN orders o ON o.id=h.order_id WHERE o.id IS NULL", Integer.class));
            } finally {
                ddl.execute("ALTER TABLE commerce.order_items DROP CONSTRAINT pg_test_snapshot_failure");
            }
        }
    }
}
