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
    private final PaymentAttemptService payments;

    OrderLifecycleService(CustomerOrderMapper customerOrderMapper, OrderLifecycleMapper orderLifecycleMapper, InventoryService inventory, OrderHistoryService history, OrderHistoryMapper historyMapper, Clock clock, PaymentAttemptService payments) {
        this.customerOrderMapper = customerOrderMapper;
        this.orderLifecycleMapper = orderLifecycleMapper;
        this.inventory=inventory; this.history=history; this.historyMapper=historyMapper; this.clock=clock; this.payments=payments;
    }

    public void pay(String orderNumber, String username) { pay(orderNumber,username,null); }

    public void pay(String orderNumber, String username, String key) {
        if (!payments.pay(orderNumber,username,key)) { throw OrderFailure.conflict("模拟支付失败，请使用新幂等键显式重试。"); }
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
