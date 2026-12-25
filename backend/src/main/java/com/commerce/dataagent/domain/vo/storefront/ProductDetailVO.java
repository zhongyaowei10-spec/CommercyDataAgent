package com.commerce.dataagent.domain.vo.storefront;

import java.util.List;

/** 游客商品详情：真实图片、描述和有效 SKU，不含后台或交易资料。 */
public record ProductDetailVO(long productId, String name, String description, String categoryName,
                              List<String> imageUrls, List<SkuOptionVO> skus) {
}
