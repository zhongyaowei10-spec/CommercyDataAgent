package com.commerce.dataagent.domain.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 结算请求及商品数量，库存和地址仍由服务层统一校验。
 *
 * @param items 本次结算提交的 SKU、购买件数及确认价格。
 * @param address 顾客本次提交的收货信息，下单时校验并保存为快照。
 */
public record CheckoutRequest(List<RequestedItem> items, AddressDTO address) {

    /**
     * 顾客确认的 SKU、数量和价格，供下单时核验。
     *
     * @param skuId SKU 规格标识。
     * @param quantity 顾客本次购买的件数，必须大于零。
     * @param unitPrice 顾客确认的单件售价，人民币元；下单时与服务端售价核对。
     */
    public record RequestedItem(long skuId, int quantity, BigDecimal unitPrice) {
    }
}
