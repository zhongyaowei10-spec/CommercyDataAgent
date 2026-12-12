package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.RefundReview;
import com.commerce.dataagent.domain.dto.ShipmentRequest;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.domain.vo.OrderSummaryVO;
import com.commerce.dataagent.service.order.FulfillmentService;
import com.commerce.dataagent.service.order.OrderQueryService;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/fulfillment/orders")
class ManagementOrderController {

    private final FulfillmentService fulfillment;
    private final OrderQueryService queries;

    ManagementOrderController(FulfillmentService fulfillment, OrderQueryService queries) {
        this.fulfillment = fulfillment;
        this.queries = queries;
    }

    @GetMapping
    List<OrderSummaryVO> orders() {
        return queries.listManaged();
    }

    @GetMapping("/{orderNumber}")
    OrderDetailVO order(@PathVariable String orderNumber) {
        return queries.managed(orderNumber);
    }

    @PostMapping("/{orderNumber}/ship")
    OrderDetailVO ship(@PathVariable String orderNumber, @RequestBody ShipmentRequest request,
                       Authentication authentication) {
        fulfillment.ship(orderNumber, authentication.getName(), request);
        return queries.managed(orderNumber);
    }

    @PostMapping("/{orderNumber}/refund-review")
    OrderDetailVO review(@PathVariable String orderNumber, @RequestBody RefundReview request,
                         Authentication authentication) {
        fulfillment.reviewRefund(orderNumber, authentication.getName(), request);
        return queries.managed(orderNumber);
    }

    @PostMapping("/{orderNumber}/refund")
    OrderDetailVO refund(@PathVariable String orderNumber,@org.springframework.web.bind.annotation.RequestHeader(value="Idempotency-Key",required=false) String key) {
        fulfillment.refund(orderNumber,key);
        return queries.managed(orderNumber);
    }
}
