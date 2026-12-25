package com.commerce.dataagent.domain.vo.checkout;

import com.commerce.dataagent.domain.dto.AddressDTO;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 限时结算预览；运费恒为零，服务器不信任客户端金额。 */
public record CheckoutPreviewVO(long previewId, long addressId, int addressRevision, AddressDTO address,
                                List<PreviewItemVO> items, BigDecimal totalAmount, BigDecimal shippingFee,
                                Instant expiresAt, List<PriceChangeVO> priceChanges) {
}
