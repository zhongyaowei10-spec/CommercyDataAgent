package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 按访问角色返回的订单详情，金额与商品信息均采用交易快照。 */
public record OrderDetailVO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt,
                            AddressVO address, List<OrderItemVO> items, ShipmentVO shipment, List<RefundVO> refunds) {
}
