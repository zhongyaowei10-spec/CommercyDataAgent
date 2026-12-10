package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record OrderSummaryVO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt) {
}
