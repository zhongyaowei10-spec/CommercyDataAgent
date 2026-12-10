package com.commerce.dataagent.domain.dto;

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
