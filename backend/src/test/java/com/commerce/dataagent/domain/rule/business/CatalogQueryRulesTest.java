package com.commerce.dataagent.domain.rule.business;

import com.commerce.dataagent.domain.dto.business.CatalogQuery;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 目录查询参数的有界与文本转义规则。 */
class CatalogQueryRulesTest {

    @Test
    void normalizesValidParameters() {
        CatalogQuery query = CatalogQueryRules.normalize("  收纳篮 ", 1L, "ACTIVE", 20, 10);

        assertEquals("%收纳篮%", query.pattern());
        assertEquals(1L, query.categoryId());
        assertEquals("ACTIVE", query.status());
        assertEquals(20, query.offset());
        assertEquals(10, query.limit());
    }

    @Test
    void emptyKeywordMatchesEverything() {
        assertEquals("%%", CatalogQueryRules.normalize(null, null, null, 0, 10).pattern());
        assertEquals("%%", CatalogQueryRules.likePattern("   "));
    }

    @Test
    void escapesSqlWildcardsAsPlainText() {
        assertEquals("%100\\%\\_\\_\\%%", CatalogQueryRules.likePattern("100%__%"));
        assertEquals("%a\\\\b%", CatalogQueryRules.likePattern("a\\b"));
    }

    @Test
    void rejectsInvalidPaginationStatusAndLongKeyword() {
        assertThrows(IllegalArgumentException.class, () -> CatalogQueryRules.normalize(null, null, null, -1, 10));
        assertThrows(IllegalArgumentException.class, () -> CatalogQueryRules.normalize(null, null, null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> CatalogQueryRules.normalize(null, null, null, 0, 101));
        assertThrows(IllegalArgumentException.class, () -> CatalogQueryRules.normalize(null, 0L, null, 0, 10));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogQueryRules.normalize(null, null, "DRAFT", 0, 10));
        assertThrows(IllegalArgumentException.class,
                () -> CatalogQueryRules.normalize("x".repeat(101), null, null, 0, 10));
    }
}
