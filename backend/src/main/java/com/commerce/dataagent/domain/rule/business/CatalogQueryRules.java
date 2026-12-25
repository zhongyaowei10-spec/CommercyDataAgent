package com.commerce.dataagent.domain.rule.business;

import com.commerce.dataagent.domain.dto.business.CatalogQuery;
import java.util.Set;

/** 目录查询参数规则：关键词按普通文本处理，分页有界，状态只允许已知值。 */
public final class CatalogQueryRules {

    private static final Set<String> STATUSES = Set.of("ACTIVE", "INACTIVE");

    private CatalogQueryRules() {
    }

    public static CatalogQuery normalize(String keyword, Long categoryId, String status, int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 100) {
            throw new IllegalArgumentException("分页参数无效：offset 须非负，limit 为 1 至 100。");
        }
        if (categoryId != null && categoryId <= 0) {
            throw new IllegalArgumentException("分类参数无效。");
        }
        if (status != null && !STATUSES.contains(status)) {
            throw new IllegalArgumentException("商品状态参数无效。");
        }
        String text = keyword == null ? "" : keyword.strip();
        if (text.length() > 100) {
            throw new IllegalArgumentException("关键词最多 100 个字符。");
        }
        return new CatalogQuery(likePattern(text), categoryId, status, offset, limit);
    }

    /** 把 % 与 _ 转义为普通文本，避免关键词变成 SQL 通配符。 */
    public static String likePattern(String keyword) {
        String text = keyword == null ? "" : keyword.strip();
        StringBuilder escaped = new StringBuilder("%");
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\\' || character == '%' || character == '_') {
                escaped.append('\\');
            }
            escaped.append(character);
        }
        return escaped.append('%').toString();
    }
}
