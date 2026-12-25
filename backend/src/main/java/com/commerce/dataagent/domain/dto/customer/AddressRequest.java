package com.commerce.dataagent.domain.dto.customer;

/**
 * 顾客新增或编辑本人地址的请求。
 *
 * @param recipient 收货人姓名。
 * @param phone 收货联系电话。
 * @param street 详细收货地址。
 * @param isDefault 是否设为默认地址；新增时为空按首条或非默认处理。
 * @param revision 编辑时必须提交读取到的修订号，用于并发保护；新增时忽略。
 */
public record AddressRequest(String recipient, String phone, String street, Boolean isDefault, Integer revision) {
}
