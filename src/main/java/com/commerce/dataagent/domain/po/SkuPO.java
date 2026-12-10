package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;

public record SkuPO(long skuId, String skuCode, String name, long categoryId, String categoryName,
                    BigDecimal unitPrice, int availableQuantity) {
}
