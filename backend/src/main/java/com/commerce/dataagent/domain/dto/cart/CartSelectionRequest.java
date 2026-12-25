package com.commerce.dataagent.domain.dto.cart;

/** 勾选或取消勾选购物车条目。 */
public record CartSelectionRequest(boolean selected, int revision) {
}
