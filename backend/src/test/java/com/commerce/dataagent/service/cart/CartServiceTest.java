package com.commerce.dataagent.service.cart;

import com.commerce.dataagent.domain.po.cart.CartRowPO;
import com.commerce.dataagent.domain.vo.cart.CartItemVO;
import com.commerce.dataagent.exception.CartFailure;
import com.commerce.dataagent.mapper.CartMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 持久购物车的核心归属、合并、修订与失效提示规则。 */
@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock CartMapper cart;
    private CartService service;

    @BeforeEach
    void setUp() {
        service = new CartService(cart);
        lenient().when(cart.lockOwnerId("customer-a")).thenReturn(7L);
    }

    @Test
    void addCreatesNewItemWithConfirmedPrice() {
        when(cart.listOwned(7L)).thenReturn(List.of());
        when(cart.countOwned(7L)).thenReturn(0);
        when(cart.findCurrentPrice(1L)).thenReturn(Optional.of(new BigDecimal("129.00")));
        when(cart.insert(7L, 1L, 2, new BigDecimal("129.00"))).thenReturn(11L);
        when(cart.findItem(7L, 11L)).thenReturn(Optional.of(row(11L, 1L, 2, true, "129.00", "129.00", 20)));

        CartItemVO added = service.add("customer-a", 1L, 2);

        assertEquals(11L, added.id());
        assertEquals(new BigDecimal("129.00"), added.confirmedUnitPrice());
        verify(cart).insert(7L, 1L, 2, new BigDecimal("129.00"));
    }

    @Test
    void addingSameSkuMergesQuantityWithoutDuplicateRow() {
        when(cart.listOwned(7L)).thenReturn(List.of(row(11L, 1L, 2, true, "129.00", "129.00", 20)));
        when(cart.findCurrentPrice(1L)).thenReturn(Optional.of(new BigDecimal("129.00")));
        when(cart.updateQuantity(11L, 7L, 5, new BigDecimal("129.00"), 1)).thenReturn(1);
        when(cart.findItem(7L, 11L)).thenReturn(Optional.of(row(11L, 1L, 5, true, "129.00", "129.00", 20)));

        CartItemVO merged = service.add("customer-a", 1L, 3);

        assertEquals(11L, merged.id());
        assertEquals(5, merged.quantity());
        verify(cart, never()).insert(anyLong(), anyLong(), anyInt(), any());
    }

    @Test
    void invalidQuantityAndItemLimitAreRejected() {
        assertThrows(CartFailure.class, () -> service.add("customer-a", 1L, 0));
        assertThrows(CartFailure.class, () -> service.add("customer-a", 1L, 1000));

        List<CartRowPO> full = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            full.add(row(index + 1, index + 100, 1, true, "10.00", "10.00", 5));
        }
        when(cart.findCurrentPrice(999L)).thenReturn(Optional.of(new BigDecimal("10.00")));
        when(cart.listOwned(7L)).thenReturn(full);

        assertThrows(CartFailure.class, () -> service.add("customer-a", 999L, 1));
        verify(cart, never()).insert(anyLong(), anyLong(), anyInt(), any());
    }

    @Test
    void staleRevisionIsRejectedOnQuantityAndSelection() {
        when(cart.listOwned(7L)).thenReturn(List.of(row(11L, 1L, 2, true, "129.00", "129.00", 20)));
        when(cart.findCurrentPrice(1L)).thenReturn(Optional.of(new BigDecimal("129.00")));

        assertThrows(CartFailure.class, () -> service.updateQuantity("customer-a", 11L, 3, 9));
        assertThrows(CartFailure.class, () -> service.updateSelected("customer-a", 11L, false, 9));
        assertThrows(CartFailure.class, () -> service.delete("customer-a", 11L, 9));
    }

    @Test
    void priceChangeAndOutOfStockAndUnavailableAreDistinguished() {
        when(cart.listOwned(7L)).thenReturn(List.of(
                row(11L, 1L, 2, true, "129.00", "139.00", 20),
                row(12L, 2L, 1, true, "60.00", "60.00", 0),
                unavailableRow(13L, 3L, 1)));

        List<CartItemVO> items = service.list("customer-a");

        assertEquals("PRICE_CHANGED", items.get(0).issue());
        assertEquals(new BigDecimal("129.00"), items.get(0).confirmedUnitPrice());
        assertEquals(new BigDecimal("139.00"), items.get(0).currentUnitPrice());
        assertEquals("OUT_OF_STOCK", items.get(1).issue());
        assertEquals("UNAVAILABLE", items.get(2).issue());

        CartFailure rejected = assertThrows(CartFailure.class,
                () -> service.updateQuantity("customer-a", 13L, 2, 1));
        assertEquals(409, rejected.getStatusCode().value());
    }

    @Test
    void deleteSelectedUsesOwnerScope() {
        when(cart.deleteSelected(7L)).thenReturn(2);
        service.deleteSelected("customer-a");
        verify(cart).deleteSelected(7L);
    }

    private static CartRowPO row(long id, long skuId, int quantity, boolean selected,
                                 String confirmed, String current, int available) {
        return new CartRowPO(id, 7L, skuId, "SKU-" + skuId, "商品" + skuId, "分类",
                "规格", quantity, selected, new BigDecimal(confirmed), new BigDecimal(current),
                available, 1, "ACTIVE", "ACTIVE", true);
    }

    private static CartRowPO unavailableRow(long id, long skuId, int quantity) {
        return new CartRowPO(id, 7L, skuId, "SKU-" + skuId, "商品" + skuId, "分类",
                "规格", quantity, true, new BigDecimal("10.00"), new BigDecimal("10.00"),
                5, 1, "ACTIVE", "INACTIVE", true);
    }
}
