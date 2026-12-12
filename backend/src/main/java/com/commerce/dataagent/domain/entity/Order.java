package com.commerce.dataagent.domain.entity;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 订单表的持久化实体，包含收货地址快照。
 *
 * @param id 订单数据库主键，用于关联明细、事件和履约记录。
 * @param orderNumber 对外使用的业务订单号。
 * @param status 订单当前生命周期状态。
 * @param totalAmount 整单应付金额，人民币元；本期无优惠且免运费。
 * @param createdAt 该记录的创建 UTC 时刻。
 * @param recipient 下单时保存的收货人姓名。
 * @param phone 下单时保存的收货联系电话。
 * @param street 下单时保存的详细收货地址。
 */
public record Order(long id, String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt,
                    String recipient, String phone, String street) {
}
