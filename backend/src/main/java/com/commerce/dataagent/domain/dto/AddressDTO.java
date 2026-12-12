package com.commerce.dataagent.domain.dto;

/** 结算请求中的收货信息，校验后保存为订单地址快照。 */
public record AddressDTO(String recipient, String phone, String street) {
}
