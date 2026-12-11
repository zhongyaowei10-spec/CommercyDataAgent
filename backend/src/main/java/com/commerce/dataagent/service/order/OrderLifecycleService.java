package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.OrderEventType;
import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import com.commerce.dataagent.mapper.OrderLifecycleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 编排订单支付与关闭，维护状态迁移、库存和事件的一致性。 */
@Service
public class OrderLifecycleService {

    private final CustomerOrderMapper customerOrderMapper;
    private final OrderLifecycleMapper orderLifecycleMapper;

    OrderLifecycleService(CustomerOrderMapper customerOrderMapper, OrderLifecycleMapper orderLifecycleMapper) {
        this.customerOrderMapper = customerOrderMapper;
        this.orderLifecycleMapper = orderLifecycleMapper;
    }

    @Transactional
    public void pay(String orderNumber, String username) {
        Order order = lockOwned(orderNumber, username);
        if (orderLifecycleMapper.hasEvent(order.id(), OrderEventType.PAYMENT)) {
            return;
        }
        requireStatus(order, OrderStatus.PENDING_PAYMENT, "只有待支付订单可以模拟支付。");
        for (OrderItemPO orderItem : customerOrderMapper.items(order.id())) {
            int affectedRows = orderLifecycleMapper.consumeStock(orderItem.skuId(), orderItem.quantity());
            requireUpdated(affectedRows, "Could not consume order stock");
        }
        orderLifecycleMapper.addEvent(order.id(), OrderEventType.PAYMENT, order.totalAmount());
        changeStatus(order, OrderStatus.PENDING_SHIPMENT);
    }

    @Transactional
    public void close(String orderNumber, String username) {
        Order order = lockOwned(orderNumber, username);
        if (order.status() == OrderStatus.CLOSED) {
            return;
        }
        requireStatus(order, OrderStatus.PENDING_PAYMENT, "只有待支付订单可以关单。");
        for (OrderItemPO orderItem : customerOrderMapper.items(order.id())) {
            int affectedRows = orderLifecycleMapper.releaseStock(orderItem.skuId(), orderItem.quantity());
            requireUpdated(affectedRows, "Could not release order stock");
        }
        changeStatus(order, OrderStatus.CLOSED);
    }

    Order lockOwned(String orderNumber, String username) {
        return OrderQueryService.requireOrder(customerOrderMapper.lockOwned(orderNumber, username));
    }

    void changeStatus(Order order, OrderStatus nextStatus) {
        int affectedRows = orderLifecycleMapper.changeStatus(order.id(), order.status(), nextStatus);
        requireUpdated(affectedRows, "Order state changed during transaction");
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
