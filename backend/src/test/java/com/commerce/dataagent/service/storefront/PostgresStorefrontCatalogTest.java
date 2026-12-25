package com.commerce.dataagent.service.storefront;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.vo.storefront.CategoryVO;
import com.commerce.dataagent.domain.vo.storefront.ProductDetailVO;
import com.commerce.dataagent.domain.vo.storefront.ProductPageVO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CatalogMapper;
import com.commerce.dataagent.service.business.CatalogService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实 PostgreSQL 验证公开目录、后台分页与库存流水的边界。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_storefront_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_CATALOG_IT", matches = "true")
class PostgresStorefrontCatalogTest {

    @DynamicPropertySource
    static void mediaDirectory(DynamicPropertyRegistry registry) {
        registry.add("commerce.media.directory", () -> System.getProperty("java.io.tmpdir") + "/commerce-catalog-it");
    }

    @Autowired StorefrontCatalogService storefront;
    @Autowired CatalogService catalog;
    @Autowired CatalogMapper catalogMapper;
    @Autowired JdbcTemplate jdbc;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final java.util.List<String> createdProductCodes = new java.util.ArrayList<>();

    @BeforeEach
    void authenticateOperator() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", null, List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        for (String code : createdProductCodes) {
            jdbc.update("UPDATE media_assets SET product_id = NULL, position = NULL, bound_at = NULL, "
                    + "status = 'READY_UNBOUND' WHERE product_id IN (SELECT id FROM products WHERE product_code = ?)", code);
            jdbc.update("DELETE FROM products WHERE product_code = ?", code);
        }
        createdProductCodes.clear();
        jdbc.update("DELETE FROM inventory_movements WHERE source_type = 'FIXTURE' AND source_id LIKE ?", "catalog-it-" + suffix + "%");
        jdbc.update("UPDATE categories SET sort_order = id * 10 WHERE id IN (1, 2)");
    }

    @Test
    void publicListUsesRealPublishedProductsAndStablePagination() {
        List<CategoryVO> categories = storefront.categories();
        assertEquals(2, categories.size());
        assertEquals("家居", categories.get(0).name());

        ProductPageVO first = storefront.products("收纳", 1L, 0, 1);
        assertEquals(1, first.total());
        assertEquals(1, first.items().size());
        assertEquals("棉麻收纳篮", first.items().get(0).name());
        assertTrue(first.items().get(0).primaryImageUrl().startsWith("/api/media/"));

        ProductPageVO empty = storefront.products("不存在的商品", null, 0, 12);
        assertEquals(0, empty.total());
        assertTrue(empty.items().isEmpty());

        assertThrows(OrderFailure.class, () -> storefront.products(null, null, 0, 51));
    }

    @Test
    void detailShowsRealImagesAndMarksSoldOutSku() {
        ProductDetailVO detail = storefront.detail(1);
        assertEquals("棉麻收纳篮", detail.name());
        assertEquals(1, detail.imageUrls().size());
        assertFalse(detail.skus().isEmpty());
        assertFalse(detail.skus().get(0).soldOut());

        jdbc.update("UPDATE skus SET stock_quantity = reserved_quantity WHERE id = ?", detail.skus().get(0).skuId());
        try {
            assertTrue(storefront.detail(1).skus().get(0).soldOut());
        } finally {
            jdbc.update("UPDATE skus SET stock_quantity = 20 WHERE id = ?", detail.skus().get(0).skuId());
        }
    }

    @Test
    void unpublishedProductsAreExcludedFromPublicCatalog() {
        jdbc.update("UPDATE categories SET active = FALSE WHERE id = 1");
        try {
            assertEquals(0, storefront.products(null, 1L, 0, 12).total());
            assertThrows(OrderFailure.class, () -> storefront.detail(1));
        } finally {
            jdbc.update("UPDATE categories SET active = TRUE WHERE id = 1");
        }

        jdbc.update("UPDATE products SET status = 'INACTIVE' WHERE id = 1");
        try {
            assertThrows(OrderFailure.class, () -> storefront.detail(1));
        } finally {
            jdbc.update("UPDATE products SET status = 'ACTIVE' WHERE id = 1");
        }
    }

    @Test
    void adminProductQueryCoversMoreThanOnePage() {
        for (int index = 0; index < 25; index++) {
            String code = "CAT-IT-" + suffix + "-" + index;
            createdProductCodes.add(code);
            jdbc.update("INSERT INTO products(product_code,name,description,category_id,status,created_at) "
                    + "VALUES(?,?,'',1,'ACTIVE',CURRENT_TIMESTAMP(6))", code, "分页商品 " + index);
        }
        var page = catalog.queryProducts("CAT-IT-" + suffix, null, "ACTIVE", 10, 10);

        assertTrue(page.total() >= 25);
        assertEquals(10, page.items().size());
        assertEquals(10, page.offset());
        long distinct = page.items().stream().map(item -> item.id()).distinct().count();
        assertEquals(10, distinct);
    }

    @Test
    void adminMovementQueryFiltersByShanghaiDay() {
        long skuId = 1L;
        for (int day = 8; day <= 10; day++) {
            jdbc.update("INSERT INTO inventory_movements(sku_id,sequence_no,movement_type,stock_delta,reserved_delta,"
                            + "stock_before,stock_after,reserved_before,reserved_after,source_type,source_id,"
                            + "idempotency_key,actor_type,occurred_at) "
                            + "VALUES(?,?,'MANUAL_ADJUST',1,0,20,21,0,0,'FIXTURE',?,?,'SYSTEM',?::timestamptz)",
                    skuId, 9000 + day, "catalog-it-" + suffix + "-" + day,
                    "catalog-it-" + suffix + "-" + day, "2026-12-" + day + "T04:00:00Z");
        }
        var page = catalog.movements(skuId, 0, "2026-12-09", "2026-12-09", 0, 10);

        assertEquals(1, page.total());
        assertEquals(1, page.items().size());
        assertEquals(9009L, ((Number) page.items().get(0).get("sequenceNo")).longValue());
    }
}
