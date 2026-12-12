package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** 经营明细视图，保留交易发生时的商品快照和指标事件时间。 */
@Getter
@Setter
public class AnalyticsDetailVO {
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
