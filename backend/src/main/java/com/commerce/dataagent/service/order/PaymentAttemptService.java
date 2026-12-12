package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.OrderEventType;
import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.integration.payment.SimulatedFundsGateway;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.business.InventoryService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 失败作为可提交结果返回；上层在本事务结束后才转换为HTTP错误。 */
@Service
public class PaymentAttemptService {
    private final CustomerOrderMapper orders;
    private final OrderLifecycleMapper events;
    private final OrderHistoryMapper orderTimes;
    private final FundsAttemptMapper attempts;
    private final InventoryService inventory;
    private final OrderHistoryService history;
    private final SimulatedFundsGateway gateway;
    private final Clock clock;
    public PaymentAttemptService(CustomerOrderMapper orders,OrderLifecycleMapper events,OrderHistoryMapper orderTimes,
            FundsAttemptMapper attempts,InventoryService inventory,OrderHistoryService history,SimulatedFundsGateway gateway,Clock clock) {
        this.orders=orders; this.events=events; this.orderTimes=orderTimes; this.attempts=attempts;
        this.inventory=inventory; this.history=history; this.gateway=gateway; this.clock=clock;
    }

    @Transactional
    public boolean pay(String number,String username,String requestKey) {
        String key=key(requestKey);
        Order order=OrderQueryService.requireOrder(orders.lockOwned(number,username));
        Map<String,Object> previous=attempts.payment(order.id(),key);
        if (previous!=null) { return replay(previous,order.totalAmount()); }
        if (events.hasEvent(order.id(),OrderEventType.PAYMENT)) { return true; }
        OrderLifecycleService.requireStatus(order,OrderStatus.PENDING_PAYMENT,"只有待支付订单可以支付。");
        Instant time=clock.instant(); Instant expiry=orderTimes.expiry(order.id());
        if (expiry!=null && !time.isBefore(expiry)) { throw OrderFailure.conflict("订单已超过支付时限。"); }
        boolean success=gateway.succeeds("PAYMENT");
        attempts.addPayment(order.id(),key,order.totalAmount(),success ? "SUCCEEDED" : "FAILED",success ? null : "SIMULATED_DECLINED",time);
        if (!success) { return false; }
        for (OrderItemPO item:orders.items(order.id())) {
            inventory.change(item.skuId(),"PAYMENT_DEDUCT",-item.quantity(),-item.quantity(),order.id(),"payment-"+order.id(),null,username);
        }
        attempts.event(order.id(),"PAYMENT",order.totalAmount(),time);
        history.transition(order,OrderStatus.PENDING_SHIPMENT,null,username,time);
        return true;
    }

    @Transactional
    public boolean refund(String number,String requestKey) {
        String key=key(requestKey);
        Order order=OrderQueryService.requireOrder(orders.lockManaged(number));
        Map<String,Object> previous=attempts.refund(order.id(),key);
        if (previous!=null) { return replay(previous,order.totalAmount()); }
        if (events.hasEvent(order.id(),OrderEventType.REFUND)) { return true; }
        OrderLifecycleService.requireStatus(order,OrderStatus.REFUND_APPROVED,"退款须先审核批准。");
        Map<String,Object> refund=attempts.activeRefund(order.id());
        BigDecimal paid=attempts.paidAmount(order.id());
        if (refund==null || paid==null || paid.compareTo(order.totalAmount())!=0
                || ((BigDecimal)refund.get("requested_amount")).compareTo(paid)!=0) {
            throw OrderFailure.conflict("退款申请与原支付金额不一致。");
        }
        long refundId=((Number)refund.get("id")).longValue(); Instant time=clock.instant();
        boolean success=gateway.succeeds("REFUND");
        attempts.addRefund(refundId,order.id(),key,paid,success ? "SUCCEEDED" : "FAILED",success ? null : "SIMULATED_DECLINED",time);
        if (attempts.refundStatus(refundId,success ? "REFUNDED" : "FAILED",success ? time : null,time)!=1) {
            throw OrderFailure.conflict("退款申请已变化。");
        }
        if (!success) { return false; }
        for (OrderItemPO item:orders.items(order.id())) {
            inventory.change(item.skuId(),"REFUND_RESTORE",item.quantity(),0,order.id(),"refund-"+order.id(),null,null);
        }
        attempts.event(order.id(),"REFUND",paid,time);
        history.transition(order,OrderStatus.REFUNDED,null,null,time);
        return true;
    }

    private boolean replay(Map<String,Object> result,BigDecimal amount) {
        if (((BigDecimal)result.get("amount")).compareTo(amount)!=0) { throw OrderFailure.conflict("幂等键对应金额不一致。"); }
        return "SUCCEEDED".equals(result.get("status"));
    }
    private String key(String key) {
        if (key==null) { return UUID.randomUUID().toString(); }
        if (key.isBlank() || key.length()>100) { throw OrderFailure.invalid("幂等键长度须为1至100。"); }
        return key;
    }
}
