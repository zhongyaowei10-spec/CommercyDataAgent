package com.commerce.dataagent.domain.dto;

/** 订单交易事件类型，用于持久化及经营指标的事件口径。 */
public enum OrderEventType {
    PAYMENT,
    REFUND
}
