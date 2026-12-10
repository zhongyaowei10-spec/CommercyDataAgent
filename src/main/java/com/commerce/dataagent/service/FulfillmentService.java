package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.dto.OrderEventType;
import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.dto.RefundRequest;
import com.commerce.dataagent.domain.dto.RefundReview;
import com.commerce.dataagent.domain.dto.RefundStatus;
import com.commerce.dataagent.domain.dto.ShipmentRequest;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.domain.po.OrderPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import com.commerce.dataagent.mapper.FulfillmentMapper;
import com.commerce.dataagent.mapper.OrderLifecycleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.commerce.dataagent.service.OrderLifecycleService.requireStatus;
import static com.commerce.dataagent.service.OrderLifecycleService.requireUpdated;

@Service
public class FulfillmentService {

    private final CustomerOrderMapper orders;
    private final FulfillmentMapper fulfillment;
    private final OrderLifecycleMapper lifecycle;
    private final OrderLifecycleService transitions;

    FulfillmentService(CustomerOrderMapper orders, FulfillmentMapper fulfillment, OrderLifecycleMapper lifecycle,
                       OrderLifecycleService transitions) {
        this.orders = orders;
        this.fulfillment = fulfillment;
        this.lifecycle = lifecycle;
        this.transitions = transitions;
    }

    @Transactional
    public void ship(String number, String operator, ShipmentRequest request) {
        if (CheckoutService.invalidText(request.carrier(), 80) || CheckoutService.invalidText(request.trackingNumber(), 80)) {
            throw OrderFailure.invalid("请填写承运商和运单号，各不超过 80 字。");
        }
        OrderPO order = lockManaged(number);
        requireStatus(order, OrderStatus.PENDING_SHIPMENT, "只有待发货且没有进行中退款的订单可以发货。");
        requireUpdated(fulfillment.ship(order.id(), request.carrier().strip(), request.trackingNumber().strip(), operator),
                "Could not record shipment");
        transitions.changeStatus(order, OrderStatus.SHIPPED);
    }

    @Transactional
    public void receive(String number, String username) {
        OrderPO order = transitions.lockOwned(number, username);
        if (order.status() == OrderStatus.COMPLETED) {
            return;
        }
        requireStatus(order, OrderStatus.SHIPPED, "只有已发货订单可以确认收货。");
        transitions.changeStatus(order, OrderStatus.COMPLETED);
    }

    @Transactional
    public void requestRefund(String number, String username, RefundRequest request) {
        if (CheckoutService.invalidText(request.reason(), 500)) {
            throw OrderFailure.invalid("请填写退款申请原因，最多 500 字。");
        }
        OrderPO order = transitions.lockOwned(number, username);
        requireStatus(order, OrderStatus.PENDING_SHIPMENT, "只有已支付、未发货且没有进行中退款的订单可以申请整单退款。");
        fulfillment.requestRefund(order.id(), request.reason().strip());
        transitions.changeStatus(order, OrderStatus.REFUND_REQUESTED);
    }

    @Transactional
    public void reviewRefund(String number, String operator, RefundReview request) {
        if (request.refundId() <= 0 || request.approved() == null) {
            throw OrderFailure.invalid("请为当前退款申请选择批准或驳回。");
        }
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.length() > 500 || (!request.approved() && reason.isEmpty())) {
            throw OrderFailure.invalid("审核说明最多 500 字，驳回时请填写原因。");
        }
        OrderPO order = lockManaged(number);
        requireStatus(order, OrderStatus.REFUND_REQUESTED, "当前订单没有待审核的退款申请。");
        RefundStatus outcome = request.approved() ? RefundStatus.APPROVED : RefundStatus.REJECTED;
        if (fulfillment.reviewRefund(order.id(), request.refundId(), outcome, reason, operator) != 1) {
            throw OrderFailure.conflict(order.status(), "退款申请已变化，请刷新后重新审核。");
        }
        transitions.changeStatus(order, request.approved() ? OrderStatus.REFUND_APPROVED : OrderStatus.PENDING_SHIPMENT);
    }

    @Transactional
    public void refund(String number) {
        OrderPO order = lockManaged(number);
        if (lifecycle.hasEvent(order.id(), OrderEventType.REFUND)) {
            return;
        }
        requireStatus(order, OrderStatus.REFUND_APPROVED, "退款须先由运营审核批准。");
        requireUpdated(fulfillment.completeRefund(order.id()), "Could not complete refund request");
        for (OrderItemPO line : orders.items(order.id())) {
            requireUpdated(lifecycle.restock(line.skuId(), line.quantity()), "Could not return refunded stock");
        }
        lifecycle.addEvent(order.id(), OrderEventType.REFUND, order.totalAmount());
        transitions.changeStatus(order, OrderStatus.REFUNDED);
    }

    private OrderPO lockManaged(String number) {
        return OrderQueryService.requireOrder(orders.lockManaged(number));
    }
}
