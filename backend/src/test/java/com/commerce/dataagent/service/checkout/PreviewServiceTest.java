package com.commerce.dataagent.service.checkout;

import com.commerce.dataagent.domain.dto.checkout.PreviewRequest;
import com.commerce.dataagent.domain.entity.CustomerAddress;
import com.commerce.dataagent.domain.po.cart.CartRowPO;
import com.commerce.dataagent.domain.po.checkout.PreviewPO;
import com.commerce.dataagent.domain.vo.checkout.CheckoutPreviewVO;
import com.commerce.dataagent.exception.PreviewFailure;
import com.commerce.dataagent.mapper.CartMapper;
import com.commerce.dataagent.mapper.CheckoutPreviewMapper;
import com.commerce.dataagent.mapper.CustomerAddressMapper;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 结算预览的 ¥318/零运费、显式变价确认与过期保护。 */
@ExtendWith(MockitoExtension.class)
class PreviewServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC);

    @Mock CartMapper cart;
    @Mock CustomerAddressMapper addresses;
    @Mock CheckoutPreviewMapper previews;
    private PreviewService service;

    @BeforeEach
    void setUp() {
        service = new PreviewService(cart, addresses, previews, CLOCK, JsonMapper.builder().build());
        lenient().when(cart.lockOwnerId("customer-a")).thenReturn(7L);
        lenient().when(cart.findOwnerId("customer-a")).thenReturn(7L);
        lenient().when(addresses.findOwned(5L, 7L)).thenReturn(new CustomerAddress(
                5L, 7L, "张小橙", "13800138000", "深圳市 1 号", true, 2, Instant.EPOCH, Instant.EPOCH));
        lenient().when(previews.insertPreview(anyLong(), anyLong(), anyInt(), anyString(), any(), any())).thenReturn(31L);
    }

    @Test
    void createsPreviewWith318TotalAndZeroShipping() {
        when(cart.lockSelected(7L)).thenReturn(List.of(
                row(11L, 1L, 2, "129.00", "129.00", 20),
                row(12L, 2L, 1, "60.00", "60.00", 20)));

        CheckoutPreviewVO preview = service.create("customer-a", new PreviewRequest(5L, false));

        assertEquals(new BigDecimal("318.00"), preview.totalAmount());
        assertEquals(BigDecimal.ZERO, preview.shippingFee());
        assertEquals(2, preview.items().size());
        assertEquals(Instant.parse("2026-12-23T10:10:00Z"), preview.expiresAt());
        assertEquals(2, preview.addressRevision());
    }

    @Test
    void priceChangeRequiresExplicitAcceptance() {
        List<CartRowPO> rows = List.of(row(11L, 1L, 2, "129.00", "139.00", 20));
        when(cart.lockSelected(7L)).thenReturn(rows);

        PreviewFailure failure = assertThrows(PreviewFailure.class,
                () -> service.create("customer-a", new PreviewRequest(5L, false)));

        assertEquals(409, failure.getStatusCode().value());
        verify(previews, never()).insertPreview(anyLong(), anyLong(), anyInt(), anyString(), any(), any());
    }

    @Test
    void acceptedPriceChangeUpdatesConfirmedPriceAndCreatesPreview() {
        when(cart.lockSelected(7L)).thenReturn(List.of(row(11L, 1L, 2, "129.00", "139.00", 20)));
        when(cart.acceptPrice(11L, 7L, new BigDecimal("139.00"), 1)).thenReturn(1);

        CheckoutPreviewVO preview = service.create("customer-a", new PreviewRequest(5L, true));

        assertEquals(new BigDecimal("278.00"), preview.totalAmount());
        verify(cart).acceptPrice(11L, 7L, new BigDecimal("139.00"), 1);
    }

    @Test
    void expiredPreviewIsRejected() {
        when(previews.findPreview(31L)).thenReturn(Optional.of(new PreviewPO(
                31L, 7L, 5L, 2, "{}", new BigDecimal("318.00"), "ACTIVE",
                Instant.parse("2026-12-23T09:59:59Z"), null)));

        assertThrows(PreviewFailure.class, () -> service.get("customer-a", 31L));
    }

    private static CartRowPO row(long id, long skuId, int quantity, String confirmed,
                                 String current, int available) {
        return new CartRowPO(id, 7L, skuId, "SKU", "商品", "分类", "规格", quantity, true,
                new BigDecimal(confirmed), new BigDecimal(current), available, 1,
                "ACTIVE", "ACTIVE", true);
    }
}
