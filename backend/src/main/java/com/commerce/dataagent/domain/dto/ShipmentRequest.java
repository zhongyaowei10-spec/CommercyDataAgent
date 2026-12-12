package com.commerce.dataagent.domain.dto;

/**
 * 订单发货请求，物流信息在发货成功后保存为交易快照。
 *
 * @param carrier 承运商名称。
 * @param trackingNumber 物流运单号，用于履约追踪。
 */
public record ShipmentRequest(String carrier, String trackingNumber) {
}
