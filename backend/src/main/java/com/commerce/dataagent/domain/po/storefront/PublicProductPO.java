package com.commerce.dataagent.domain.po.storefront;

/** 公开商品详情基础投影，不含后台字段。 */
public record PublicProductPO(long id, String name, String description, String categoryName) {
}
