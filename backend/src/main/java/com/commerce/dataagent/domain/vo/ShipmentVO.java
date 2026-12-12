package com.commerce.dataagent.domain.vo;

import java.time.Instant;

/**
 * 订单发货后保存的物流快照。
 *
 * @param carrier 承运商名称。
 * @param trackingNumber 物流运单号，用于履约追踪。
 * @param shippedAt 实际登记发货的 UTC 时刻。
 */
public record ShipmentVO(String carrier, String trackingNumber, Instant shippedAt) {
}
