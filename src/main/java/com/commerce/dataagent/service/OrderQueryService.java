package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.po.OrderPO;
import com.commerce.dataagent.domain.po.OrderSummaryPO;
import com.commerce.dataagent.domain.po.ShipmentPO;
import com.commerce.dataagent.domain.vo.AddressVO;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.domain.vo.OrderItemVO;
import com.commerce.dataagent.domain.vo.OrderSummaryVO;
import com.commerce.dataagent.domain.vo.RefundVO;
import com.commerce.dataagent.domain.vo.ShipmentVO;
import com.commerce.dataagent.domain.vo.SkuVO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CatalogMapper;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import com.commerce.dataagent.mapper.FulfillmentMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderQueryService {

    private final CatalogMapper catalog;
    private final CustomerOrderMapper orders;
    private final FulfillmentMapper fulfillment;

    OrderQueryService(CatalogMapper catalog, CustomerOrderMapper orders, FulfillmentMapper fulfillment) {
        this.catalog = catalog;
        this.orders = orders;
        this.fulfillment = fulfillment;
    }

    public List<SkuVO> listCatalog() {
        return catalog.list().stream()
                .map(sku -> new SkuVO(sku.skuId(), sku.skuCode(), sku.name(), sku.categoryId(), sku.categoryName(),
                        sku.unitPrice(), sku.availableQuantity()))
                .toList();
    }

    public List<OrderSummaryVO> listOwned(String username) {
        return orders.listOwned(username).stream().map(OrderQueryService::toSummary).toList();
    }

    public List<OrderSummaryVO> listManaged() {
        return orders.listManaged().stream().map(OrderQueryService::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public OrderDetailVO owned(String number, String username) {
        return detail(findOwned(number, username), false);
    }

    @Transactional(readOnly = true)
    public OrderDetailVO managed(String number) {
        return detail(requireOrder(orders.findManaged(number)), true);
    }

    OrderPO findOwned(String number, String username) {
        return requireOrder(orders.findOwned(number, username));
    }

    OrderDetailVO detail(OrderPO order, boolean includeReviewer) {
        AddressVO address = order.recipient() == null ? null : new AddressVO(order.recipient(), order.phone(), order.street());
        List<OrderItemVO> items = orders.items(order.id()).stream()
                .map(item -> new OrderItemVO(item.skuId(), item.skuCode(), item.productName(), item.categoryId(),
                        item.categoryName(), item.unitPrice(), item.quantity(), item.lineAmount()))
                .toList();
        ShipmentPO shipment = fulfillment.shipment(order.id());
        ShipmentVO shipmentView = shipment == null ? null
                : new ShipmentVO(shipment.carrier(), shipment.trackingNumber(), shipment.shippedAt());
        List<RefundVO> refunds = fulfillment.refunds(order.id(), includeReviewer).stream()
                .map(refund -> new RefundVO(refund.id(), refund.reason(), refund.status(), refund.requestedAt(),
                        refund.reviewedBy(), refund.reviewReason(), refund.reviewedAt(),
                        refund.refundedAt(), refund.refundedAmount()))
                .toList();

        return new OrderDetailVO(order.orderNumber(), order.status(), order.totalAmount(), order.createdAt(),
                address, items, shipmentView, refunds);
    }

    static OrderPO requireOrder(OrderPO order) {
        if (order == null) {
            throw OrderFailure.missing();
        }
        return order;
    }

    private static OrderSummaryVO toSummary(OrderSummaryPO order) {
        return new OrderSummaryVO(order.orderNumber(), order.status(), order.totalAmount(), order.createdAt());
    }
}
