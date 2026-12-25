package com.commerce.dataagent.domain.vo.cart;

import java.math.BigDecimal;

/** 顾客购物车展示项；issue 为 null 表示当前可用，否则为失效或变价原因。 */
public record CartItemVO(long id, long skuId, String skuCode, String name, String categoryName,
                         String specification, BigDecimal confirmedUnitPrice, BigDecimal currentUnitPrice,
                         int quantity, int availableQuantity, boolean selected, int revision, String issue) {
}
