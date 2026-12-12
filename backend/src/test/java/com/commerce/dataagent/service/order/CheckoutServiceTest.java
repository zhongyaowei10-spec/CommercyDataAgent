package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.dto.CheckoutRequest.RequestedItem;
import com.commerce.dataagent.domain.po.SkuPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CatalogMapper;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import java.math.BigDecimal;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CheckoutServiceTest {

    private final CatalogMapper catalog = mock(CatalogMapper.class);
    private final CustomerOrderMapper orders = mock(CustomerOrderMapper.class);
    private final CheckoutService checkout = new CheckoutService(catalog, orders, mock(OrderQueryService.class), mock(com.commerce.dataagent.service.business.CatalogService.class), mock(com.commerce.dataagent.service.business.InventoryService.class), mock(OrderHistoryService.class));
    private final AddressDTO address = new AddressDTO("收货人", "123", "地址");

    @Test
    void duplicateSkuIsRejectedBeforeLockingOrWriting() {
        RequestedItem item = new RequestedItem(1, 1, BigDecimal.TEN);
        CheckoutRequest request = new CheckoutRequest(Arrays.asList(item, item), address);

        assertThrows(OrderFailure.class, () -> checkout.create("customer-a", request));

        verifyNoInteractions(catalog, orders);
    }

    @Test
    void nullItemIsRejectedBeforeLockingOrWriting() {
        CheckoutRequest request = new CheckoutRequest(Arrays.asList((RequestedItem) null), address);

        assertThrows(OrderFailure.class, () -> checkout.create("customer-a", request));

        verifyNoInteractions(catalog, orders);
    }

    @Test
    void skuLocksAndReservationsFollowAscendingIdDespiteRequestOrder() {
        RequestedItem higher = new RequestedItem(20, 1, BigDecimal.TEN);
        RequestedItem lower = new RequestedItem(10, 2, BigDecimal.TEN);
        when(catalog.lock(10)).thenReturn(new SkuPO(10, "LOW", "商品", 1, "分类", BigDecimal.TEN, 10));
        when(catalog.reserve(10, 2)).thenReturn(1);
        when(catalog.lock(20)).thenReturn(null);
        CheckoutRequest request = new CheckoutRequest(Arrays.asList(higher, lower), address);

        assertThrows(OrderFailure.class, () -> checkout.create("customer-a", request));

        InOrder lockOrder = inOrder(catalog);
        lockOrder.verify(catalog).lock(10);
        lockOrder.verify(catalog).lock(20);
        verifyNoInteractions(orders);
    }
}
