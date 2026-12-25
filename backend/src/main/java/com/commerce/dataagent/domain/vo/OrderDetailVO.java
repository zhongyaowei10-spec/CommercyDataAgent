package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 按访问角色返回的订单详情，金额与商品信息均采用交易快照。
 *
 * @param orderNumber 对外使用的业务订单号。
 * @param status 订单当前生命周期状态。
 * @param totalAmount 整单应付金额，人民币元；本期无优惠且免运费。
 * @param createdAt 该记录的创建 UTC 时刻。
 * @param address 订单使用的收货地址快照。
 * @param items 订单下单时形成的成交明细快照。
 * @param shipment 订单已登记的发货信息，尚未发货时为空。
 * @param refunds 该订单的退款申请及处理记录。
 * @param paymentAttempts 后台可见的支付尝试记录，顾客视图为空列表。
 */
public record OrderDetailVO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt,
                            AddressVO address, List<OrderItemVO> items, ShipmentVO shipment, List<RefundVO> refunds,
                            List<PaymentAttemptVO> paymentAttempts) {

    public OrderDetailVO(String orderNumber, OrderStatus status, BigDecimal totalAmount, Instant createdAt,
                         AddressVO address, List<OrderItemVO> items, ShipmentVO shipment, List<RefundVO> refunds) {
        this(orderNumber, status, totalAmount, createdAt, address, items, shipment, refunds, List.of());
    }
}
