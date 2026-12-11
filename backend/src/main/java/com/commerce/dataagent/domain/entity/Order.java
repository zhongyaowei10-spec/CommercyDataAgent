package com.commerce.dataagent.domain.entity;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 订单表的持久化实体，包含收货地址快照。
 */
public record Order(long id, String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt,
                    String recipient, String phone, String street) {
}
