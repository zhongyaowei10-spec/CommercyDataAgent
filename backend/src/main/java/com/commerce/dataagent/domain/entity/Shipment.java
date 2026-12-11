package com.commerce.dataagent.domain.entity;

import java.time.Instant;

/**
 * 订单发货记录的持久化实体。
 */
public record Shipment(String carrier, String trackingNumber, Instant shippedAt) {
}
