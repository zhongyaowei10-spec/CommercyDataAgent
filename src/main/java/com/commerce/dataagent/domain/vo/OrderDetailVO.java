package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderDetailVO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt,
                            AddressVO address, List<OrderItemVO> items, ShipmentVO shipment, List<RefundVO> refunds) {
}
