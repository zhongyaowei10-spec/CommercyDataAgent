package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.OrderEventType;
import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import com.commerce.dataagent.mapper.OrderLifecycleMapper;
import org.springframework.stereotype.Service;
import com.commerce.dataagent.mapper.OrderHistoryMapper;
import com.commerce.dataagent.service.business.InventoryService;
import java.time.Clock;
import java.time.Instant;
import org.springframework.transaction.annotation.Transactional;

/** 编排订单支付与关闭，维护状态迁移、库存和事件的一致性。 */
@Service
public class OrderLifecycleService {

    private final CustomerOrderMapper customerOrderMapper;
    private final OrderLifecycleMapper orderLifecycleMapper;

    private final InventoryService inventory;
    private final OrderHistoryService history;
    private final OrderHistoryMapper historyMapper;
    private final Clock clock;

    OrderLifecycleService(CustomerOrderMapper customerOrderMapper, OrderLifecycleMapper orderLifecycleMapper, InventoryService inventory, OrderHistoryService history, OrderHistoryMapper historyMapper, Clock clock) {
        this.customerOrderMapper = customerOrderMapper;
        this.orderLifecycleMapper = orderLifecycleMapper;
        this.inventory=inventory; this.history=history; this.historyMapper=historyMapper; this.clock=clock;
    }

    @Transactional
    public void pay(String orderNumber, String username) {
        Order order = lockOwned(orderNumber, username);
        if (orderLifecycleMapper.hasEvent(order.id(), OrderEventType.PAYMENT)) {
            return;
        }
        requireStatus(order, OrderStatus.PENDING_PAYMENT, "只有待支付订单可以模拟支付。");
        Instant expiry=historyMapper.expiry(order.id());
        if (expiry!=null && !clock.instant().isBefore(expiry)) { throw OrderFailure.conflict("订单已超过支付时限。"); }
        for (OrderItemPO orderItem : customerOrderMapper.items(order.id())) {
            inventory.change(orderItem.skuId(),"PAYMENT_DEDUCT",-orderItem.quantity(),-orderItem.quantity(),order.id(),"payment-"+order.id(),null,username);
        }
        orderLifecycleMapper.addEvent(order.id(), OrderEventType.PAYMENT, order.totalAmount());
        history.transition(order,OrderStatus.PENDING_SHIPMENT,null,username);
    }

    @Transactional
    public void close(String orderNumber, String username) {
        Order order = lockOwned(orderNumber, username);
        if (order.status() == OrderStatus.CLOSED) {
            return;
        }
        requireStatus(order, OrderStatus.PENDING_PAYMENT, "只有待支付订单可以关单。");
        closeOrder(order,"CUSTOMER_CANCEL",username);
    }

    @Transactional
    public void closeExpired(String number) {
        Order order=OrderQueryService.requireOrder(customerOrderMapper.lockManaged(number));
        Instant expiry=historyMapper.expiry(order.id());
        if (order.status()!=OrderStatus.PENDING_PAYMENT || expiry==null || clock.instant().isBefore(expiry)) { return; }
        closeOrder(order,"TIMEOUT",null);
    }

    private void closeOrder(Order order, String reason, String actor) {
        for (OrderItemPO item:customerOrderMapper.items(order.id())) {
            inventory.change(item.skuId(),"RELEASE",0,-item.quantity(),order.id(),"close-"+order.id(),reason,actor);
        }
        history.transition(order,OrderStatus.CLOSED,reason,actor);
    }

    Order lockOwned(String orderNumber, String username) {
        return OrderQueryService.requireOrder(customerOrderMapper.lockOwned(orderNumber, username));
    }

    void changeStatus(Order order, OrderStatus nextStatus) {
        history.transition(order,nextStatus,null,null);
    }

    static void requireStatus(Order order, OrderStatus status, String message) {
        if (order.status() != status) {
            throw OrderFailure.conflict(order.status(), message);
        }
    }

    static void requireUpdated(int rows, String message) {
        if (rows != 1) {
            throw new IllegalStateException(message);
        }
    }
}
