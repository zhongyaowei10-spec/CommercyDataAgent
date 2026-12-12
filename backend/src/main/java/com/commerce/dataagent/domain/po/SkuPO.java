package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;

/** 商品、分类及库存的联表查询投影，结算时需再次锁定并校验库存。 */
public record SkuPO(long skuId, String skuCode, String name, long categoryId, String categoryName,
                    BigDecimal unitPrice, int availableQuantity) {
}
