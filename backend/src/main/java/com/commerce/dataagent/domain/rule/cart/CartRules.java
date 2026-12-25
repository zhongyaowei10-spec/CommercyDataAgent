package com.commerce.dataagent.domain.rule.cart;

/** 购物车条目数量与上限规则。 */
public final class CartRules {

    public static final int MAX_ITEMS = 100;
    public static final int MIN_QUANTITY = 1;
    public static final int MAX_QUANTITY = 999;

    private CartRules() {
    }

    public static int requireQuantity(int quantity) {
        if (quantity < MIN_QUANTITY || quantity > MAX_QUANTITY) {
            throw new IllegalArgumentException("每种商品数量须为 1 至 999。");
        }
        return quantity;
    }

    public static int requireRevision(int revision) {
        if (revision < 1) {
            throw new IllegalArgumentException("购物车条目修订号无效。");
        }
        return revision;
    }
}
