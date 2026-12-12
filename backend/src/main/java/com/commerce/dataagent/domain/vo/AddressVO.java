package com.commerce.dataagent.domain.vo;

/**
 * 订单创建时保存的收货地址快照。
 *
 * @param recipient 下单时保存的收货人姓名。
 * @param phone 下单时保存的收货联系电话。
 * @param street 下单时保存的详细收货地址。
 */
public record AddressVO(String recipient, String phone, String street) {
}
