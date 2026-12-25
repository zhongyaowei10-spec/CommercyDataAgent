package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.entity.Shipment;
import com.commerce.dataagent.domain.po.RefundPO;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.domain.vo.RefundVO;
import com.commerce.dataagent.mapper.CatalogMapper;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import com.commerce.dataagent.mapper.FulfillmentMapper;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderQueryServiceTest {

    private final CustomerOrderMapper orders = mock(CustomerOrderMapper.class);
    private final FulfillmentMapper fulfillment = mock(FulfillmentMapper.class);
    private final OrderQueryService queries = new OrderQueryService(mock(CatalogMapper.class), orders, fulfillment,
            mock(com.commerce.dataagent.mapper.FundsAttemptMapper.class));

    @Test
    void legacyOrderRetainsNullFieldsAndUnmodifiableCollections() {
        Order order = new Order(1, "LEGACY", OrderStatus.CLOSED, BigDecimal.TEN, null, null, null, null);
        when(orders.findOwned("LEGACY", "customer-a")).thenReturn(order);
        when(orders.items(1)).thenReturn(Collections.emptyList());
        when(fulfillment.refunds(1, false)).thenReturn(Collections.emptyList());

        OrderDetailVO detail = queries.owned("LEGACY", "customer-a");

        assertNull(detail.createdAt());
        assertNull(detail.address());
        assertNull(detail.shipment());
        assertTrue(detail.items().isEmpty());
        assertTrue(detail.refunds().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> detail.items().add(null));
        assertThrows(UnsupportedOperationException.class, () -> detail.refunds().add(null));
    }

    @Test
    void managedOrderRetainsRefundOrderNullValuesAndReviewerFields() {
        Order order = new Order(2, "MANAGED", OrderStatus.CLOSED, BigDecimal.TEN, null, "收货人", "123", "地址");
        RefundPO latest = new RefundPO(12, "退款", null, null, "operator-a", "同意", null, null, null);
        RefundPO earlier = new RefundPO(11, "旧申请", null, null, null, null, null, null, null);
        when(orders.findManaged("MANAGED")).thenReturn(order);
        when(orders.items(2)).thenReturn(Collections.emptyList());
        when(fulfillment.shipment(2)).thenReturn(new Shipment("物流", "TRACK", null));
        when(fulfillment.refunds(2, true)).thenReturn(Arrays.asList(latest, earlier));

        OrderDetailVO detail = queries.managed("MANAGED");

        assertEquals("收货人", detail.address().recipient());
        assertEquals("TRACK", detail.shipment().trackingNumber());
        assertEquals(12, detail.refunds().get(0).id());
        assertEquals(11, detail.refunds().get(1).id());
        RefundVO refund = detail.refunds().get(0);
        assertEquals("operator-a", refund.reviewedBy());
        assertEquals("同意", refund.reviewReason());
        assertNull(refund.refundedAt());
        assertNull(refund.refundedAmount());
    }
}
