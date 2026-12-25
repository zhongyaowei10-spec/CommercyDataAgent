package com.commerce.dataagent.domain.dto.cart;

/** 修改购物车数量，revision 用于拒绝并发覆盖。 */
public record CartUpdateRequest(int quantity, int revision) {
}
