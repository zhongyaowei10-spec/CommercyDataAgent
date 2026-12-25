package com.commerce.dataagent.domain.vo.business;

import java.math.BigDecimal;

/** 后台 SKU 查询投影，同时给出实存、预占与可售。 */
public record SkuAdminVO(long id, String code, String name, long productId, String productName,
                         long categoryId, String categoryName, String specification, BigDecimal unitPrice,
                         String status, int stock, int reserved, int available) {
}
