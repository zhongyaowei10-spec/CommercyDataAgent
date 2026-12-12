package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** 经营分析的订单明细查询投影，事件时间与所选指标口径对应。 */
@Getter
@Setter
public class AnalyticsDetailPO {
    /** 对外使用的业务订单号。 */
    private String orderNumber;
    /** 成功事件对应的成交 SKU 标识。 */
    private long skuId;
    /** SKU 的业务编码，用于识别商品规格。 */
    private String skuCode;
    /** 下单时保存的成交商品名称快照。 */
    private String productName;
    /** 订单明细保存的成交主分类标识。 */
    private long categoryId;
    /** 订单明细保存的成交主分类名称。 */
    private String categoryName;
    /** 该成交明细的商品件数。 */
    private int quantity;
    /** 明细金额，单位元，取所选指标对应的交易口径。 */
    private BigDecimal amount;
    /** 按当前指标时间口径选取的 UTC 时刻，可能为成功事件时间或下单时间。 */
    private Instant occurredAt;
}
