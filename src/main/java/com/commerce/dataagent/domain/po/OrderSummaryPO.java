package com.commerce.dataagent.domain.po;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record OrderSummaryPO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt) {
}
