package com.commerce.dataagent.domain.rule.storefront;

import com.commerce.dataagent.domain.dto.business.CatalogQuery;
import com.commerce.dataagent.domain.rule.business.CatalogQueryRules;

/** 公开目录参数规则：关键词普通文本，分页最多 50 条，避免无界读取。 */
public final class StorefrontCatalogRules {

    private StorefrontCatalogRules() {
    }

    public static CatalogQuery normalize(String keyword, Long categoryId, int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 50) {
            throw new IllegalArgumentException("分页参数无效：offset 须非负，limit 为 1 至 50。");
        }
        if (categoryId != null && categoryId <= 0) {
            throw new IllegalArgumentException("分类参数无效。");
        }
        String text = keyword == null ? "" : keyword.strip();
        if (text.length() > 100) {
            throw new IllegalArgumentException("关键词最多 100 个字符。");
        }
        return new CatalogQuery(CatalogQueryRules.likePattern(text), categoryId, "ACTIVE", offset, limit);
    }
}
