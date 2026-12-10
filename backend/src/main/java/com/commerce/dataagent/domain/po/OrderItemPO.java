package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;

public record OrderItemPO(long skuId, String skuCode, String productName, long categoryId, String categoryName,
                          BigDecimal unitPrice, int quantity, BigDecimal lineAmount) {
}
