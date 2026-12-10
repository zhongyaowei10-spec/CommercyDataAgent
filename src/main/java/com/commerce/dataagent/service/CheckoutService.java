package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.dto.CheckoutRequest;
import com.commerce.dataagent.domain.dto.CheckoutRequest.RequestedItem;
import com.commerce.dataagent.domain.po.OrderPO;
import com.commerce.dataagent.domain.po.SkuPO;
import com.commerce.dataagent.domain.vo.OrderDetailVO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CatalogMapper;
import com.commerce.dataagent.mapper.CustomerOrderMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckoutService {

    private static final BigDecimal MAX_TOTAL = new BigDecimal("9999999999.99");
    private final CatalogMapper catalog;
    private final CustomerOrderMapper orders;
    private final OrderQueryService queries;

    CheckoutService(CatalogMapper catalog, CustomerOrderMapper orders, OrderQueryService queries) {
        this.catalog = catalog;
        this.orders = orders;
        this.queries = queries;
    }

    @Transactional
    public OrderDetailVO create(String username, CheckoutRequest request) {
        AddressDTO address = validateAddress(request.address());
        var lines = new TreeMap<Long, RequestedItem>();
        if (request.items() == null || request.items().isEmpty()) {
            throw OrderFailure.invalid("请选择商品和数量。");
        }
        for (RequestedItem item : request.items()) {
            if (item == null || item.skuId() <= 0 || item.quantity() <= 0 || item.unitPrice() == null
                    || lines.putIfAbsent(item.skuId(), item) != null) {
                throw OrderFailure.invalid("每种商品须提交一条有效数量和确认价格。");
            }
        }

        var reserved = new ArrayList<ReservedItem>();
        BigDecimal total = BigDecimal.ZERO;
        for (RequestedItem line : lines.values()) {
            SkuPO sku = catalog.lock(line.skuId());
            if (sku == null) {
                throw OrderFailure.conflict("商品已不可用，请刷新商品列表。");
            }
            if (sku.unitPrice().compareTo(line.unitPrice()) != 0) {
                throw OrderFailure.conflict(sku.name() + "价格已变化，请确认最新售价。");
            }
            if (catalog.reserve(sku.skuId(), line.quantity()) != 1) {
                throw OrderFailure.conflict(sku.name() + "库存不足，请调整购买数量。");
            }
            reserved.add(new ReservedItem(sku, line.quantity()));
            total = total.add(sku.unitPrice().multiply(BigDecimal.valueOf(line.quantity())));
        }
        if (total.compareTo(MAX_TOTAL) > 0) {
            throw OrderFailure.invalid("订单金额超出上限，请减少购买数量。");
        }

        String number = UUID.randomUUID().toString();
        if (orders.create(number, username, total, address) != 1) {
            throw OrderFailure.missing();
        }
        OrderPO order = queries.findOwned(number, username);
        for (ReservedItem line : reserved) {
            orders.addItem(order.id(), line.sku(), line.quantity());
        }
        return queries.detail(order, false);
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
