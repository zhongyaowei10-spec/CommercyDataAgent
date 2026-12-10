package com.commerce.dataagent.domain.dto;

import java.math.BigDecimal;
import java.util.List;

public record CheckoutRequest(List<RequestedItem> items, AddressDTO address) {

    public record RequestedItem(long skuId, int quantity, BigDecimal unitPrice) {
    }
}
