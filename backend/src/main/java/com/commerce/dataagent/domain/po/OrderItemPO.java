package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;

/** 订单商品快照查询投影，小计由单价和数量计算。 */
public record OrderItemPO(long skuId, String skuCode, String productName, long categoryId, String categoryName,
                          BigDecimal unitPrice, int quantity, BigDecimal lineAmount) {
}
