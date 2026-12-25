package com.commerce.dataagent.domain.vo.storefront;

import java.math.BigDecimal;

/** 商品详情中的有效规格选项；售罄仍展示但标记不可购买。 */
public record SkuOptionVO(long skuId, String skuCode, String name, String specification,
                          BigDecimal unitPrice, int availableQuantity, boolean soldOut) {
}
