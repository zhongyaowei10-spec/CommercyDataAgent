package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.entity.Shipment;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.domain.po.OrderSummaryPO;
import com.commerce.dataagent.domain.po.RefundPO;
import com.commerce.dataagent.domain.po.SkuPO;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 读取订单及交易快照，按访问角色组装接口视图。 */
@Service
public class OrderQueryService {

    private final CatalogMapper catalogMapper;
    private final CustomerOrderMapper customerOrderMapper;
    private final FulfillmentMapper fulfillmentMapper;

    OrderQueryService(CatalogMapper catalogMapper, CustomerOrderMapper customerOrderMapper,
                      FulfillmentMapper fulfillmentMapper) {
        this.catalogMapper = catalogMapper;
        this.customerOrderMapper = customerOrderMapper;
        this.fulfillmentMapper = fulfillmentMapper;
    }

    public List<SkuVO> listCatalog() {
        List<SkuVO> catalogItems = new ArrayList<>();
        for (SkuPO sku : catalogMapper.list()) {
            SkuVO catalogItem = toCatalogItem(sku);
            catalogItems.add(catalogItem);
        }
        return Collections.unmodifiableList(catalogItems);
    }

    public List<OrderSummaryVO> listOwned(String username) {
        return customerOrderMapper.listOwned(username).stream()
                .map(OrderQueryService::toSummary)
                .toList();
    }

    public List<OrderSummaryVO> listManaged() {
        return customerOrderMapper.listManaged().stream()
                .map(OrderQueryService::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderDetailVO owned(String orderNumber, String username) {
        Order order = findOwned(orderNumber, username);
        return customerDetail(order);
    }

    @Transactional(readOnly = true)
    public OrderDetailVO managed(String orderNumber) {
        Order order = requireOrder(customerOrderMapper.findManaged(orderNumber));
        boolean includeReviewer = true;
        return detail(order, includeReviewer);
    }

    Order findOwned(String orderNumber, String username) {
        return requireOrder(customerOrderMapper.findOwned(orderNumber, username));
    }

    OrderDetailVO customerDetail(Order order) {
        boolean includeReviewer = false;
        return detail(order, includeReviewer);
    }

    private OrderDetailVO detail(Order order, boolean includeReviewer) {
        AddressVO address = null;
        if (order.recipient() != null) {
            address = new AddressVO(order.recipient(), order.phone(), order.street());
        }

        List<OrderItemVO> items = new ArrayList<>();
        for (OrderItemPO item : customerOrderMapper.items(order.id())) {
            OrderItemVO itemView = toOrderItem(item);
            items.add(itemView);
        }

        Shipment shipment = fulfillmentMapper.shipment(order.id());
        ShipmentVO shipmentView = null;
        if (shipment != null) {
            shipmentView = new ShipmentVO(shipment.carrier(), shipment.trackingNumber(), shipment.shippedAt());
        }

        List<RefundVO> refunds = new ArrayList<>();
        for (RefundPO refund : fulfillmentMapper.refunds(order.id(), includeReviewer)) {
            RefundVO refundView = toRefund(refund);
            refunds.add(refundView);
        }

        // 保留原有只读集合契约，避免调用方意外修改查询结果。
        return new OrderDetailVO(order.orderNumber(), order.status(), order.totalAmount(), order.createdAt(),
                address, Collections.unmodifiableList(items), shipmentView, Collections.unmodifiableList(refunds));
    }

    static Order requireOrder(Order order) {
        if (order == null) {
            throw OrderFailure.missing();
        }
        return order;
    }

    private static OrderSummaryVO toSummary(OrderSummaryPO order) {
        return new OrderSummaryVO(order.orderNumber(), order.status(), order.totalAmount(), order.createdAt());
    }

    private static SkuVO toCatalogItem(SkuPO sku) {
        return new SkuVO(sku.skuId(), sku.skuCode(), sku.name(), sku.categoryId(), sku.categoryName(),
                sku.unitPrice(), sku.availableQuantity());
    }

    private static OrderItemVO toOrderItem(OrderItemPO item) {
        return new OrderItemVO(item.skuId(), item.skuCode(), item.productName(), item.categoryId(),
                item.categoryName(), item.unitPrice(), item.quantity(), item.lineAmount());
    }

    private static RefundVO toRefund(RefundPO refund) {
        return new RefundVO(refund.id(), refund.reason(), refund.status(), refund.requestedAt(),
                refund.reviewedBy(), refund.reviewReason(), refund.reviewedAt(),
                refund.refundedAt(), refund.refundedAmount());
    }
}
