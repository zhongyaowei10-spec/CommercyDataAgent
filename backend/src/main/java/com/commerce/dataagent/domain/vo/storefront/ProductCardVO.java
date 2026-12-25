package com.commerce.dataagent.domain.vo.storefront;

import java.math.BigDecimal;

/** 游客商品列表项：仅展示公开字段与当前最低有效 SKU 售价。 */
public record ProductCardVO(long productId, String name, long categoryId, String categoryName,
                            String primaryImageUrl, BigDecimal minPrice, int availableQuantity) {
}
