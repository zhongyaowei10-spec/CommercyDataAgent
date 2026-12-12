package com.commerce.dataagent.service.order;

import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.dto.CheckoutRequest.RequestedItem;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.po.SkuPO;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CatalogMapper;
import com.commerce.dataagent.service.business.CatalogService;
import com.commerce.dataagent.service.business.InventoryService;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 校验结算请求并按固定顺序锁定库存，在同一事务中创建订单。 */
@Service
public class CheckoutService {

    private static final BigDecimal MAX_TOTAL = new BigDecimal("9999999999.99");
    private final CatalogMapper catalogMapper;
    private final CustomerOrderMapper customerOrderMapper;
    private final OrderQueryService orderQueryService;

    private final CatalogService catalog;
    private final InventoryService inventory;
    private final OrderHistoryService history;

    CheckoutService(CatalogMapper catalogMapper, CustomerOrderMapper customerOrderMapper,
                    OrderQueryService orderQueryService, CatalogService catalog, InventoryService inventory, OrderHistoryService history) {
        this.catalogMapper = catalogMapper;
        this.customerOrderMapper = customerOrderMapper;
        this.orderQueryService = orderQueryService;
        this.catalog=catalog; this.inventory=inventory; this.history=history;
    }

    @Transactional
    public OrderDetailVO create(String username, CheckoutRequest request) {
        AddressDTO address = validateAddress(request.address());
        // 按 SKU ID 升序加锁，保持并发下单时的锁顺序一致。
        SortedMap<Long, RequestedItem> requestedItems = new TreeMap<>();
        if (request.items() == null || request.items().isEmpty()) {
            throw OrderFailure.invalid("请选择商品和数量。");
        }
        for (RequestedItem item : request.items()) {
            if (item == null || item.skuId() <= 0 || item.quantity() <= 0 || item.unitPrice() == null) {
                throw OrderFailure.invalid("每种商品须提交一条有效数量和确认价格。");
            }
            RequestedItem previousItem = requestedItems.putIfAbsent(item.skuId(), item);
            if (previousItem != null) {
                throw OrderFailure.invalid("每种商品须提交一条有效数量和确认价格。");
            }
        }

        catalog.lockForCheckout(new ArrayList<>(requestedItems.keySet()));
        List<ReservedItem> reservedItems = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (RequestedItem requestedItem : requestedItems.values()) {
            SkuPO sku = catalogMapper.lock(requestedItem.skuId());
            if (sku == null) {
                throw OrderFailure.conflict("商品已不可用，请刷新商品列表。");
            }
            if (sku.unitPrice().compareTo(requestedItem.unitPrice()) != 0) {
                throw OrderFailure.conflict(sku.name() + "价格已变化，请确认最新售价。");
            }
            if (sku.availableQuantity() < requestedItem.quantity()) {
                throw OrderFailure.conflict(sku.name() + "库存不足，请调整购买数量。");
            }
            reservedItems.add(new ReservedItem(sku, requestedItem.quantity()));
            BigDecimal lineAmount = sku.unitPrice().multiply(BigDecimal.valueOf(requestedItem.quantity()));
            total = total.add(lineAmount);
        }
        if (total.compareTo(MAX_TOTAL) > 0) {
            throw OrderFailure.invalid("订单金额超出上限，请减少购买数量。");
        }

        String orderNumber = UUID.randomUUID().toString();
        int createdRows = customerOrderMapper.create(orderNumber, username, total, address);
        if (createdRows != 1) {
            throw OrderFailure.missing();
        }
        Order order = orderQueryService.findOwned(orderNumber, username);
        history.created(order,username);
        for (ReservedItem reservedItem : reservedItems) {
            inventory.change(reservedItem.sku().skuId(),"RESERVE",0,reservedItem.quantity(),order.id(),"reserve-"+order.id(),null,username);
            customerOrderMapper.addItem(order.id(), reservedItem.sku(), reservedItem.quantity());
        }
        return orderQueryService.customerDetail(order);
    }

    private static AddressDTO validateAddress(AddressDTO address) {
        if (address == null || invalidText(address.recipient(), 100) || invalidText(address.phone(), 32)
                || invalidText(address.street(), 255)) {
            throw OrderFailure.invalid("请填写有效的收货人、联系电话和详细地址。");
        }
        return new AddressDTO(address.recipient().strip(), address.phone().strip(), address.street().strip());
    }

    static boolean invalidText(String text, int maxLength) {
        return text == null || text.isBlank() || text.length() > maxLength;
    }

    private record ReservedItem(SkuPO sku, int quantity) {
    }
}
