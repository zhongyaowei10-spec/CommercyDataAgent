package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;

/** 订单商品明细快照，单价及小计单位为元。 */
public record OrderItemVO(long skuId, String skuCode, String productName, long categoryId, String categoryName,
                          BigDecimal unitPrice, int quantity, BigDecimal lineAmount) {
}
