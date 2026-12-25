package com.commerce.dataagent.controller;

import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.dto.RefundRequest;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.domain.vo.business.PageVO;
import com.commerce.dataagent.domain.vo.OrderSummaryVO;
import com.commerce.dataagent.domain.vo.SkuVO;
import com.commerce.dataagent.service.order.CheckoutService;
import com.commerce.dataagent.service.order.FulfillmentService;
import com.commerce.dataagent.service.order.OrderLifecycleService;
import com.commerce.dataagent.service.order.OrderQueryService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customer")
class CustomerOrderController {

    private final CheckoutService checkout;
    private final OrderLifecycleService lifecycle;
    private final FulfillmentService fulfillment;
    private final OrderQueryService queries;

    CustomerOrderController(CheckoutService checkout, OrderLifecycleService lifecycle,
                            FulfillmentService fulfillment, OrderQueryService queries) {
        this.checkout = checkout;
        this.lifecycle = lifecycle;
        this.fulfillment = fulfillment;
        this.queries = queries;
    }

    @GetMapping("/catalog")
    List<SkuVO> catalog() {
        return queries.listCatalog();
    }

    @GetMapping("/orders")
    List<OrderSummaryVO> orders(Authentication authentication) {
        return queries.listOwned(authentication.getName());
    }

    @GetMapping("/orders/page")
    PageVO<OrderSummaryVO> ordersPage(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit,
            Authentication authentication) {
        return queries.listOwnedPage(authentication.getName(), status, fromDate, toDate, offset, limit);
    }

    @GetMapping("/orders/{orderNumber}")
    OrderDetailVO order(@PathVariable String orderNumber, Authentication authentication) {
        return queries.owned(orderNumber, authentication.getName());
    }

    @PostMapping("/orders")
    ResponseEntity<OrderDetailVO> create(@RequestBody CheckoutRequest request, Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).body(checkout.create(authentication.getName(), request));
    }

    @PostMapping("/orders/{orderNumber}/pay")
    OrderDetailVO pay(@PathVariable String orderNumber, Authentication authentication, @org.springframework.web.bind.annotation.RequestHeader(value="Idempotency-Key",required=false) String key) {
        lifecycle.pay(orderNumber, authentication.getName(),key);
        return queries.owned(orderNumber, authentication.getName());
    }

    @PostMapping("/orders/{orderNumber}/close")
    OrderDetailVO close(@PathVariable String orderNumber, Authentication authentication) {
        lifecycle.close(orderNumber, authentication.getName());
        return queries.owned(orderNumber, authentication.getName());
    }

    @PostMapping("/orders/{orderNumber}/receive")
    OrderDetailVO receive(@PathVariable String orderNumber, Authentication authentication) {
        fulfillment.receive(orderNumber, authentication.getName());
        return queries.owned(orderNumber, authentication.getName());
    }

    @PostMapping("/orders/{orderNumber}/refund-request")
    OrderDetailVO requestRefund(@PathVariable String orderNumber, @RequestBody RefundRequest request,
                                Authentication authentication) {
        fulfillment.requestRefund(orderNumber, authentication.getName(), request);
        return queries.owned(orderNumber, authentication.getName());
    }
}
