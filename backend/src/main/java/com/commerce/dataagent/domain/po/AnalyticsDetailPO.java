package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** 经营分析的订单明细查询投影，事件时间与所选指标口径对应。 */
@Getter
@Setter
public class AnalyticsDetailPO {
    private String orderNumber;
    private long skuId;
    private String skuCode;
    private String productName;
    private long categoryId;
    private String categoryName;
    private int quantity;
    /** 明细金额，单位元，取所选指标对应的交易口径。 */
    private BigDecimal amount;
    private Instant occurredAt;
}
