package com.commerce.dataagent.domain.dto;

/** 订单生命周期状态，状态迁移由订单业务服务校验。 */
public enum OrderStatus {
    PENDING_PAYMENT,
    PENDING_SHIPMENT,
    SHIPPED,
    COMPLETED,
    REFUND_REQUESTED,
    REFUND_APPROVED,
    REFUNDED,
    CLOSED
}
