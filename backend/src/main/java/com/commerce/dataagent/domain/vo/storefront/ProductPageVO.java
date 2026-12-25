package com.commerce.dataagent.domain.vo.storefront;

import java.util.List;

/** 游客商品分页结果。 */
public record ProductPageVO(List<ProductCardVO> items, long total, int offset, int limit) {
}
