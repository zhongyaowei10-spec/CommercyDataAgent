package com.commerce.dataagent.domain.dto;

/** 订单发货请求，物流信息在发货成功后保存为交易快照。 */
public record ShipmentRequest(String carrier, String trackingNumber) {
}
