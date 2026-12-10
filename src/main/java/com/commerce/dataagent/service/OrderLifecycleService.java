package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.dto.OrderEventType;
import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.domain.po.OrderPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import com.commerce.dataagent.mapper.OrderLifecycleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderLifecycleService {

    private final CustomerOrderMapper orders;
    private final OrderLifecycleMapper lifecycle;

    OrderLifecycleService(CustomerOrderMapper orders, OrderLifecycleMapper lifecycle) {
        this.orders = orders;
        this.lifecycle = lifecycle;
    }

    @Transactional
    public void pay(String number, String username) {
        OrderPO order = lockOwned(number, username);
        if (lifecycle.hasEvent(order.id(), OrderEventType.PAYMENT)) {
            return;
        }
        requireStatus(order, OrderStatus.PENDING_PAYMENT, "只有待支付订单可以模拟支付。");
        for (OrderItemPO line : orders.items(order.id())) {
            requireUpdated(lifecycle.consumeStock(line.skuId(), line.quantity()), "Could not consume order stock");
        }
        lifecycle.addEvent(order.id(), OrderEventType.PAYMENT, order.totalAmount());
        changeStatus(order, OrderStatus.PENDING_SHIPMENT);
    }

    @Transactional
    public void close(String number, String username) {
        OrderPO order = lockOwned(number, username);
        if (order.status() == OrderStatus.CLOSED) {
            return;
        }
        requireStatus(order, OrderStatus.PENDING_PAYMENT, "只有待支付订单可以关单。");
        for (OrderItemPO line : orders.items(order.id())) {
            requireUpdated(lifecycle.releaseStock(line.skuId(), line.quantity()), "Could not release order stock");
        }
        changeStatus(order, OrderStatus.CLOSED);
    }

    OrderPO lockOwned(String number, String username) {
        return OrderQueryService.requireOrder(orders.lockOwned(number, username));
    }

    void changeStatus(OrderPO order, OrderStatus next) {
        requireUpdated(lifecycle.changeStatus(order.id(), order.status(), next), "Order state changed during transaction");
    }

    static void requireStatus(OrderPO order, OrderStatus status, String message) {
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
