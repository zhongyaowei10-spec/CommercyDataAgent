package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.OrderHistoryMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 调用方已锁订单，当前状态与有序历史在同一事务写入。 */
@Service
@Transactional(propagation=Propagation.MANDATORY)
public class OrderHistoryService {
    private final OrderHistoryMapper mapper;
    private final Clock clock;
    public OrderHistoryService(OrderHistoryMapper mapper, Clock clock) { this.mapper=mapper; this.clock=clock; }
    public void created(Order order, String actor) {
        mapper.add(order.id(),null,OrderStatus.PENDING_PAYMENT,"CREATED",null,actor,order.createdAt(),"created");
    }
    public void transition(Order order, OrderStatus next, String reason, String actor) {
        transition(order,next,reason,actor,clock.instant());
    }
    public void transition(Order order, OrderStatus next, String reason, String actor, Instant time) {
        if (mapper.transition(order.id(),order.status(),next,reason,time)!=1) { throw OrderFailure.conflict("订单状态已变化。"); }
        mapper.add(order.id(),order.status(),next,"TRANSITION",reason,actor,time,UUID.randomUUID().toString());
    }
}
