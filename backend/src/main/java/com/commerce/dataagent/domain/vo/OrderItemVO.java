package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;

public record OrderItemVO(long skuId, String skuCode, String productName, long categoryId, String categoryName,
                          BigDecimal unitPrice, int quantity, BigDecimal lineAmount) {
}
