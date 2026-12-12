package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;

/**
 * 商城可售商品视图，价格单位为元，可售数量以查询时库存为准。
 *
 * @param skuId SKU 规格标识。
 * @param skuCode SKU 的业务编码，用于识别商品规格。
 * @param name 面向业务用户展示的名称。
 * @param categoryId 商品当前主分类标识。
 * @param categoryName 商品主分类的展示名称。
 * @param unitPrice 单件售价，人民币元，保留两位小数。
 * @param availableQuantity 当前可售件数，即账面库存减去待支付预占。
 */
public record SkuVO(long skuId, String skuCode, String name, long categoryId, String categoryName,
                    BigDecimal unitPrice, int availableQuantity) {
}
