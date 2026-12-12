package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;

/** 商城可售商品视图，价格单位为元，可售数量以查询时库存为准。 */
public record SkuVO(long skuId, String skuCode, String name, long categoryId, String categoryName,
                    BigDecimal unitPrice, int availableQuantity) {
}
