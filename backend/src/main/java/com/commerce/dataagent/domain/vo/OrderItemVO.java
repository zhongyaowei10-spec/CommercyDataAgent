package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;

/**
 * 订单商品明细快照，单价及小计单位为元。
 *
 * @param skuId 成交明细对应的 SKU 标识。
 * @param skuCode SKU 的业务编码，用于识别商品规格。
 * @param productName 下单时保存的成交商品名称快照。
 * @param categoryId 下单时保存的成交主分类标识。
 * @param categoryName 下单时保存的成交主分类名称。
 * @param unitPrice 下单时锁定的成交单价，人民币元。
 * @param quantity 该成交明细购买的件数。
 * @param lineAmount 成交单价乘数量得到的明细金额，人民币元。
 */
public record OrderItemVO(long skuId, String skuCode, String productName, long categoryId, String categoryName,
                          BigDecimal unitPrice, int quantity, BigDecimal lineAmount) {
}
