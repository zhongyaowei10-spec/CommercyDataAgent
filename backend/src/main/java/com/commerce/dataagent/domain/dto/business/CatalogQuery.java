package com.commerce.dataagent.domain.dto.business;

/** 后台目录与库存的筛选分页参数，均已由规则层校验。 */
public record CatalogQuery(String pattern, Long categoryId, String status, int offset, int limit) {
}
