package com.commerce.dataagent.job;

import com.commerce.dataagent.service.order.OrderExpiryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="commerce.orders.expiry-enabled",havingValue="true",matchIfMissing=true)
public class OrderExpiryJob {
    private final OrderExpiryService service;
    public OrderExpiryJob(OrderExpiryService service) { this.service=service; }
    @Scheduled(fixedDelayString="${commerce.orders.expiry-delay:30000}")
    public void run() { service.scan(); }
}
