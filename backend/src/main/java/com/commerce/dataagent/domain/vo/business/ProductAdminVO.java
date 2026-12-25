package com.commerce.dataagent.domain.vo.business;

import java.time.Instant;

/** 后台商品查询投影，不含成本、账号或履约资料。 */
public record ProductAdminVO(long id, String code, String name, String description,
                             long categoryId, String categoryName, String status, int revision,
                             Instant createdAt) {
}
