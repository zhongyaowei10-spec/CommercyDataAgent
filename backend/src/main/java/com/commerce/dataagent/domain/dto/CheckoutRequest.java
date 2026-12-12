package com.commerce.dataagent.domain.dto;

import java.math.BigDecimal;
import java.util.List;

/** 结算请求及商品数量，库存和地址仍由服务层统一校验。 */
public record CheckoutRequest(List<RequestedItem> items, AddressDTO address) {

    public record RequestedItem(long skuId, int quantity, BigDecimal unitPrice) {
    }
}
