package com.commerce.dataagent.domain.po;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 订单列表查询投影，不承担订单写入职责。
 *
 * @param orderNumber 对外使用的业务订单号。
 * @param status 订单当前生命周期状态。
 * @param totalAmount 整单应付金额，人民币元；本期无优惠且免运费。
 * @param createdAt 该记录的创建 UTC 时刻。
 */
public record OrderSummaryPO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt) {
}
