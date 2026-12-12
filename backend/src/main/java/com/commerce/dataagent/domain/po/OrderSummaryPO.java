package com.commerce.dataagent.domain.po;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** 订单列表查询投影，不承担订单写入职责。 */
public record OrderSummaryPO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt) {
}
