package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;

public record SkuVO(long skuId, String skuCode, String name, long categoryId, String categoryName,
                    BigDecimal unitPrice, int availableQuantity) {
}
