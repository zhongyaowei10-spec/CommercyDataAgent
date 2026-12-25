package com.commerce.dataagent.domain.po.checkout;

import java.math.BigDecimal;
import java.time.Instant;

/** 结算预览落库投影。 */
public record PreviewPO(long id, long ownerId, long addressId, int addressRevision, String addressJson,
                        BigDecimal totalAmount, String status, Instant expiresAt, String consumedOrderNumber) {
}
