package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.OrderEventType;
import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.dto.RefundRequest;
import com.commerce.dataagent.domain.dto.RefundReview;
import com.commerce.dataagent.domain.dto.RefundStatus;
import com.commerce.dataagent.domain.dto.ShipmentRequest;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import com.commerce.dataagent.mapper.FulfillmentMapper;
import com.commerce.dataagent.mapper.OrderLifecycleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.commerce.dataagent.service.order.OrderLifecycleService.requireStatus;
import static com.commerce.dataagent.service.order.OrderLifecycleService.requireUpdated;

/** 编排发货、退款申请及审核，维护订单与库存的事务一致性。 */
@Service
public class FulfillmentService {

    private final CustomerOrderMapper customerOrderMapper;
    private final FulfillmentMapper fulfillmentMapper;
    private final OrderLifecycleMapper orderLifecycleMapper;
    private final OrderLifecycleService orderLifecycleService;
    private final com.commerce.dataagent.service.business.InventoryService inventory;
    private final OrderHistoryService history;
    private final java.time.Clock clock;

    FulfillmentService(CustomerOrderMapper customerOrderMapper, FulfillmentMapper fulfillmentMapper,
                       OrderLifecycleMapper orderLifecycleMapper, OrderLifecycleService orderLifecycleService, com.commerce.dataagent.service.business.InventoryService inventory, OrderHistoryService history, java.time.Clock clock) {
        this.customerOrderMapper = customerOrderMapper;
        this.fulfillmentMapper = fulfillmentMapper;
        this.orderLifecycleMapper = orderLifecycleMapper;
        this.orderLifecycleService = orderLifecycleService;
        this.inventory=inventory; this.history=history; this.clock=clock;
    }

    @Transactional
    public void ship(String orderNumber, String operatorUsername, ShipmentRequest request) {
        if (CheckoutService.invalidText(request.carrier(), 80) || CheckoutService.invalidText(request.trackingNumber(), 80)) {
            throw OrderFailure.invalid("请填写承运商和运单号，各不超过 80 字。");
        }
        Order order = lockManaged(orderNumber);
        requireStatus(order, OrderStatus.PENDING_SHIPMENT, "只有待发货且没有进行中退款的订单可以发货。");
        String carrier = request.carrier().strip();
        String trackingNumber = request.trackingNumber().strip();
        int affectedRows = fulfillmentMapper.ship(order.id(), carrier, trackingNumber, operatorUsername);
        requireUpdated(affectedRows, "Could not record shipment");
        history.transition(order,OrderStatus.SHIPPED,null,operatorUsername);
    }

    @Transactional
    public void receive(String orderNumber, String username) {
        Order order = orderLifecycleService.lockOwned(orderNumber, username);
        if (order.status() == OrderStatus.COMPLETED) {
            return;
        }
        requireStatus(order, OrderStatus.SHIPPED, "只有已发货订单可以确认收货。");
        java.time.Instant received=clock.instant();
        fulfillmentMapper.receive(order.id(),received);
        history.transition(order,OrderStatus.COMPLETED,null,username,received);
    }

    @Transactional
    public void requestRefund(String orderNumber, String username, RefundRequest request) {
        if (CheckoutService.invalidText(request.reason(), 500)) {
            throw OrderFailure.invalid("请填写退款申请原因，最多 500 字。");
        }
        Order order = orderLifecycleService.lockOwned(orderNumber, username);
        requireStatus(order, OrderStatus.PENDING_SHIPMENT, "只有已支付、未发货且没有进行中退款的订单可以申请整单退款。");
        fulfillmentMapper.requestRefund(order.id(), request.reason().strip());
        history.transition(order,OrderStatus.REFUND_REQUESTED,null,username);
    }

    @Transactional
    public void reviewRefund(String orderNumber, String operatorUsername, RefundReview request) {
        if (request.refundId() <= 0 || request.approved() == null) {
            throw OrderFailure.invalid("请为当前退款申请选择批准或驳回。");
        }
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.length() > 500 || (!request.approved() && reason.isEmpty())) {
            throw OrderFailure.invalid("审核说明最多 500 字，驳回时请填写原因。");
        }
        Order order = lockManaged(orderNumber);
        requireStatus(order, OrderStatus.REFUND_REQUESTED, "当前订单没有待审核的退款申请。");
        RefundStatus refundStatus;
        OrderStatus nextOrderStatus;
        if (request.approved()) {
            refundStatus = RefundStatus.APPROVED;
            nextOrderStatus = OrderStatus.REFUND_APPROVED;
        } else {
            refundStatus = RefundStatus.REJECTED;
            nextOrderStatus = OrderStatus.PENDING_SHIPMENT;
        }
        int affectedRows = fulfillmentMapper.reviewRefund(
                order.id(), request.refundId(), refundStatus, reason, operatorUsername);
        if (affectedRows != 1) {
            throw OrderFailure.conflict(order.status(), "退款申请已变化，请刷新后重新审核。");
        }
        history.transition(order,nextOrderStatus,request.approved() ? "REFUND_APPROVED" : "REFUND_REJECTED",operatorUsername);
    }

    @Transactional
    public void refund(String orderNumber) {
        Order order = lockManaged(orderNumber);
        if (orderLifecycleMapper.hasEvent(order.id(), OrderEventType.REFUND)) {
            return;
        }
        requireStatus(order, OrderStatus.REFUND_APPROVED, "退款须先由运营审核批准。");
        int completedRows = fulfillmentMapper.completeRefund(order.id());
        requireUpdated(completedRows, "Could not complete refund request");
        for (OrderItemPO orderItem : customerOrderMapper.items(order.id())) {
            inventory.change(orderItem.skuId(),"REFUND_RESTORE",orderItem.quantity(),0,order.id(),"refund-"+order.id(),null,null);
        }
        orderLifecycleMapper.addEvent(order.id(), OrderEventType.REFUND, order.totalAmount());
        history.transition(order,OrderStatus.REFUNDED,null,null);
    }

    private Order lockManaged(String orderNumber) {
        return OrderQueryService.requireOrder(customerOrderMapper.lockManaged(orderNumber));
    }
}
