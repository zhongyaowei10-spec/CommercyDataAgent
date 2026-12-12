package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** 订单列表摘要，金额单位为元，完整明细通过详情接口读取。 */
public record OrderSummaryVO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt) {
}
