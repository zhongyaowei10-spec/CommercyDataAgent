package com.commerce.dataagent.service.business;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.exception.OrderFailure;
import java.util.List;
import com.commerce.dataagent.service.order.*;
import com.commerce.dataagent.domain.dto.*;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import java.math.BigDecimal;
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
class CommerceLifecycleTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean(name="knowledgeMilvusClient")
    io.milvus.client.MilvusServiceClient milvus;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.commerce.dataagent.integration.payment.SimulatedFundsGateway funds;
    @Autowired CheckoutService checkout;
    @Autowired PaymentAttemptService attempts;

    @BeforeEach void successfulFunds() { org.mockito.Mockito.when(funds.succeeds(org.mockito.ArgumentMatchers.anyString())).thenReturn(true); }
    @Autowired OrderLifecycleService lifecycle;
    @Autowired FulfillmentService fulfillment;
    @Autowired JdbcTemplate jdbc;

    OrderDetailVO order() {
        return checkout.create("customer-a",new CheckoutRequest(List.of(new CheckoutRequest.RequestedItem(1,2,new BigDecimal("129.00"))),new AddressDTO("测试","123","测试地址")));
    }
    long id(String number) { return jdbc.queryForObject("SELECT id FROM orders WHERE order_number=?",Long.class,number); }

    @Test
    void failedAttemptsPersistAndRetryCannotDoubleDeduct() {
        OrderDetailVO order=order(); long id=id(order.orderNumber());
        org.mockito.Mockito.when(funds.succeeds("PAYMENT")).thenReturn(false,true);
        assertFalse(attempts.pay(order.orderNumber(),"customer-a","failed-key"));
        assertFalse(attempts.pay(order.orderNumber(),"customer-a","failed-key"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE order_id=? AND status='FAILED'",Integer.class,id));
        assertEquals(20,jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1",Integer.class));
        assertTrue(attempts.pay(order.orderNumber(),"customer-a","retry-key"));
        assertTrue(attempts.pay(order.orderNumber(),"customer-a","retry-key"));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE order_id=?",Integer.class,id));
        assertEquals(18,jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1",Integer.class));
    }

    @Test
    void failedRefundKeepsActiveClaimAndDoesNotRestoreStock() {
        OrderDetailVO order=order(); long id=id(order.orderNumber()); lifecycle.pay(order.orderNumber(),"customer-a");
        fulfillment.requestRefund(order.orderNumber(),"customer-a",new RefundRequest("不需要"));
        long refund=jdbc.queryForObject("SELECT id FROM order_refunds WHERE order_id=?",Long.class,id);
        fulfillment.reviewRefund(order.orderNumber(),"operator-a",new RefundReview(refund,true,"同意"));
        org.mockito.Mockito.when(funds.succeeds("REFUND")).thenReturn(false,true);
        assertFalse(attempts.refund(order.orderNumber(),"refund-fail"));
        assertEquals("FAILED",jdbc.queryForObject("SELECT refund_status FROM order_refunds WHERE id=?",String.class,refund));
        assertThrows(OrderFailure.class,()->fulfillment.ship(order.orderNumber(),"operator-a",new ShipmentRequest("测试","TEST")));
        assertEquals(18,jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1",Integer.class));
        assertTrue(attempts.refund(order.orderNumber(),"refund-retry"));
        assertTrue(attempts.refund(order.orderNumber(),"refund-retry"));
        assertEquals(20,jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1",Integer.class));
    }

    @Test
    void createAndClosePreserveStockAndOrderedHistory() {
        OrderDetailVO order=order(); long id=id(order.orderNumber());
        assertEquals(2,jdbc.queryForObject("SELECT reserved_quantity FROM skus WHERE id=1",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE order_id=? AND movement_type='RESERVE'",Integer.class,id));
        lifecycle.close(order.orderNumber(),"customer-a"); lifecycle.close(order.orderNumber(),"customer-a");
        assertEquals(0,jdbc.queryForObject("SELECT reserved_quantity FROM skus WHERE id=1",Integer.class));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM order_status_history WHERE order_id=?",Integer.class,id));
        assertEquals("CUSTOMER_CANCEL",jdbc.queryForObject("SELECT close_reason FROM orders WHERE id=?",String.class,id));
    }

    @Test
    void successfulPaymentAndRefundChangeStockExactlyOnce() {
        OrderDetailVO order=order(); long id=id(order.orderNumber());
        lifecycle.pay(order.orderNumber(),"customer-a"); lifecycle.pay(order.orderNumber(),"customer-a");
        assertEquals(18,jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE order_id=? AND movement_type='PAYMENT_DEDUCT'",Integer.class,id));
        fulfillment.requestRefund(order.orderNumber(),"customer-a",new RefundRequest("不需要"));
        long refund=jdbc.queryForObject("SELECT id FROM order_refunds WHERE order_id=?",Long.class,id);
        fulfillment.reviewRefund(order.orderNumber(),"operator-a",new RefundReview(refund,true,"同意"));
        fulfillment.refund(order.orderNumber()); fulfillment.refund(order.orderNumber());
        assertEquals(20,jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM order_events WHERE order_id=? AND event_type='REFUND'",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE order_id=? AND movement_type='REFUND_RESTORE'",Integer.class,id));
    }

    @Test
    void refusesExpiredPaymentAndRecordsReceiptTime() {
        OrderDetailVO order=order();
        jdbc.update("UPDATE orders SET payment_expires_at=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE order_number=?",order.orderNumber());
        assertThrows(OrderFailure.class,()->lifecycle.pay(order.orderNumber(),"customer-a"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM order_events WHERE order_id=?",Integer.class,id(order.orderNumber())));
        OrderDetailVO next=order(); lifecycle.pay(next.orderNumber(),"customer-a");
        fulfillment.ship(next.orderNumber(),"operator-a",new ShipmentRequest("测试承运","TEST-1"));
        fulfillment.receive(next.orderNumber(),"customer-a");
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM orders o JOIN order_shipments s ON s.order_id=o.id WHERE o.order_number=? AND o.received_at=s.received_at",Integer.class,next.orderNumber()));
    }
}
