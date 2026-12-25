package com.commerce.dataagent.domain.dto.cart;

/** 加入购物车请求，重复加入按 SKU 合并数量。 */
public record CartAddRequest(long skuId, int quantity) {
}
