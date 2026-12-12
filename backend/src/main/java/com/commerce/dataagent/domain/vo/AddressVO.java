package com.commerce.dataagent.domain.vo;

/** 订单创建时保存的收货地址快照。 */
public record AddressVO(String recipient, String phone, String street) {
}
