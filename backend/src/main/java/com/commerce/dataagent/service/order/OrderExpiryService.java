package com.commerce.dataagent.service.order;

import com.commerce.dataagent.mapper.OrderHistoryMapper;
import java.time.Clock;
import org.springframework.stereotype.Service;

/** 分批扫描，逐单复用持锁关单；不持有长时间扫描事务。 */
@Service
public class OrderExpiryService {
    private final OrderHistoryMapper mapper;
    private final OrderLifecycleService lifecycle;
    private final Clock clock;
    public OrderExpiryService(OrderHistoryMapper mapper, OrderLifecycleService lifecycle, Clock clock) {
        this.mapper=mapper; this.lifecycle=lifecycle; this.clock=clock;
    }
    public void scan() {
        for (String number:mapper.expired(clock.instant())) { lifecycle.closeExpired(number); }
    }
}
