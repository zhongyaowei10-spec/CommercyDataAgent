package com.commerce.dataagent.domain.dto;

/**
 * 结算请求中的收货信息，校验后保存为订单地址快照。
 *
 * @param recipient 顾客填写的收货人姓名。
 * @param phone 顾客填写的收货联系电话。
 * @param street 顾客填写的详细收货地址。
 */
public record AddressDTO(String recipient, String phone, String street) {
}
