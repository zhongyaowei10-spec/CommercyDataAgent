package com.commerce.dataagent.domain.entity;

import java.time.Instant;

/**
 * 订单发货记录的持久化实体。
 *
 * @param carrier 承运商名称。
 * @param trackingNumber 物流运单号，用于履约追踪。
 * @param shippedAt 实际登记发货的 UTC 时刻。
 */
public record Shipment(String carrier, String trackingNumber, Instant shippedAt) {
}
