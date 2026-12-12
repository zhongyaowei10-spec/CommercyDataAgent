package com.commerce.dataagent.domain.vo;

import java.time.Instant;

/** 订单发货后保存的物流快照。 */
public record ShipmentVO(String carrier, String trackingNumber, Instant shippedAt) {
}
