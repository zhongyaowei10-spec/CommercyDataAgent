package com.commerce.dataagent.domain.po.cart;

import java.math.BigDecimal;

/** 购物车行与当前目录状态投影，用于标注失效与变价原因。 */
public record CartRowPO(long id, long ownerId, long skuId, String skuCode, String name,
                        String categoryName, String specification, int quantity, boolean selected,
                        BigDecimal confirmedUnitPrice, BigDecimal currentUnitPrice, int availableQuantity,
                        int revision, String skuStatus, String productStatus, boolean categoryActive) {
}
