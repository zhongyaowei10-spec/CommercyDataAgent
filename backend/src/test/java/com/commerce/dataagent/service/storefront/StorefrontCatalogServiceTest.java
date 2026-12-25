package com.commerce.dataagent.service.storefront;

import com.commerce.dataagent.domain.dto.business.CatalogQuery;
import com.commerce.dataagent.domain.po.storefront.PublicProductPO;
import com.commerce.dataagent.domain.vo.storefront.CategoryVO;
import com.commerce.dataagent.domain.vo.storefront.ProductCardVO;
import com.commerce.dataagent.domain.vo.storefront.ProductDetailVO;
import com.commerce.dataagent.domain.vo.storefront.SkuOptionVO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.CatalogMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 游客目录的过滤、分页与详情只读边界。 */
@ExtendWith(MockitoExtension.class)
class StorefrontCatalogServiceTest {

    @Mock CatalogMapper catalog;
    private StorefrontCatalogService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-20T15:59:59Z"), ZoneOffset.UTC);
        service = new StorefrontCatalogService(catalog, clock);
    }

    @Test
    void weeklyRecommendationsRollOverAtMondayMidnightInShanghai() {
        ProductCardVO card = new ProductCardVO(1L, "收纳篮", 1L, "家居",
                "/api/media/9", new BigDecimal("129.00"), 2);
        when(catalog.listWeeklyRecommendations(2971L)).thenReturn(List.of(card));
        when(catalog.listWeeklyRecommendations(2972L)).thenReturn(List.of());

        assertEquals(List.of(card), service.weeklyRecommendations());

        Clock monday = Clock.fixed(Instant.parse("2026-12-20T16:00:00Z"), ZoneOffset.UTC);
        StorefrontCatalogService nextWeek = new StorefrontCatalogService(catalog, monday);
        assertEquals(List.of(), nextWeek.weeklyRecommendations());
        verify(catalog).listWeeklyRecommendations(2972L);
    }

    @Test
    void categoriesComeFromActiveOnesOnly() {
        when(catalog.listActiveCategories()).thenReturn(List.of(new CategoryVO(1L, "家居", "HOME")));

        assertEquals(1, service.categories().size());
    }

    @Test
    void productsReturnBoundedPageWithTotal() {
        when(catalog.countPublicProducts(any())).thenReturn(12L);
        when(catalog.listPublicProducts(any())).thenReturn(List.of());
        var page = service.products("  收纳篮 ", 1L, 10, 10);

        ArgumentCaptor<CatalogQuery> query = ArgumentCaptor.forClass(CatalogQuery.class);
        verify(catalog).listPublicProducts(query.capture());
        assertEquals("%收纳篮%", query.getValue().pattern());
        assertEquals(1L, query.getValue().categoryId());
        assertEquals(10, page.offset());
        assertEquals(12L, page.total());
    }

    @Test
    void invalidPaginationIsRejectedBeforeReading() {
        assertThrows(OrderFailure.class, () -> service.products(null, null, -1, 10));
        assertThrows(OrderFailure.class, () -> service.products(null, null, 0, 51));

        verify(catalog, never()).listPublicProducts(any());
    }

    @Test
    void detailCombinesRealProductImagesAndActiveSkus() {
        when(catalog.findPublicProduct(1L)).thenReturn(Optional.of(
                new PublicProductPO(1L, "收纳篮", "真实描述", "家居")));
        when(catalog.listPublicImages(1L)).thenReturn(List.of("/api/media/9", "/api/media/10"));
        when(catalog.listPublicSkus(1L)).thenReturn(List.of(new SkuOptionVO(
                1L, "HOME-01", "棉麻收纳篮", "大号", new BigDecimal("129.00"), 0, true)));

        ProductDetailVO detail = service.detail(1L);

        assertEquals("真实描述", detail.description());
        assertEquals(List.of("/api/media/9", "/api/media/10"), detail.imageUrls());
        assertEquals(true, detail.skus().get(0).soldOut());
    }

    @Test
    void missingOrUnpublishedProductIsNotExposed() {
        when(catalog.findPublicProduct(1L)).thenReturn(Optional.empty());
        when(catalog.findPublicProduct(2L)).thenReturn(Optional.of(
                new PublicProductPO(2L, "空商品", "", "家居")));
        when(catalog.listPublicSkus(2L)).thenReturn(List.of());
        assertThrows(OrderFailure.class, () -> service.detail(1L));
        assertThrows(OrderFailure.class, () -> service.detail(2L));
        verify(catalog, never()).listPublicImages(anyLong());
    }
}
