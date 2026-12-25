package com.commerce.dataagent.service.business;

import com.commerce.dataagent.domain.dto.business.CatalogRequest;
import com.commerce.dataagent.domain.vo.business.PageVO;
import com.commerce.dataagent.domain.vo.business.ProductAdminVO;
import com.commerce.dataagent.exception.OrderFailure;
import com.commerce.dataagent.mapper.BusinessMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 商品发布前置条件与后台有界检索的核心规则。 */
@ExtendWith(MockitoExtension.class)
class CatalogServiceTest {

    @Mock BusinessMapper mapper;
    @Mock InventoryService inventory;
    private CatalogService catalog;

    @BeforeEach
    void setUp() {
        catalog = new CatalogService(mapper, inventory, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", null, List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        lenient().when(mapper.productCategory(anyLong())).thenReturn(1L);
        lenient().when(mapper.lockCategory(anyLong())).thenReturn(Map.of("id", 1L, "active", true));
        lenient().when(mapper.lockProduct(anyLong())).thenReturn(
                Map.of("id", 5L, "category_id", 1L, "status", "ACTIVE"));
        lenient().when(mapper.updateProduct(anyLong(), any())).thenReturn(1);
        lenient().when(mapper.findProductCodeOwner(any())).thenReturn(null);
        lenient().when(mapper.findSkuCodeOwner(any())).thenReturn(null);
    }

    @Test
    void activeProductCanBeSavedWhenAllPublishedAssetsExist() {
        CatalogRequest request = product("ACTIVE");
        when(mapper.categoryActive(5L)).thenReturn(true);
        when(mapper.activeSkuCount(5L)).thenReturn(1);
        when(mapper.primaryImageCount(5L)).thenReturn(1);

        assertEquals(5L, catalog.saveProduct(5L, request));
    }

    @Test
    void activeProductRequiresPrimaryImage() {
        when(mapper.categoryActive(5L)).thenReturn(true);
        when(mapper.activeSkuCount(5L)).thenReturn(1);
        when(mapper.primaryImageCount(5L)).thenReturn(0);

        assertThrows(OrderFailure.class, () -> catalog.saveProduct(5L, product("ACTIVE")));
    }

    @Test
    void activeProductRequiresAnActiveSku() {
        when(mapper.categoryActive(5L)).thenReturn(true);
        when(mapper.activeSkuCount(5L)).thenReturn(0);

        assertThrows(OrderFailure.class, () -> catalog.saveProduct(5L, product("ACTIVE")));
    }

    @Test
    void activeProductRequiresAnActiveCategory() {
        when(mapper.categoryActive(5L)).thenReturn(false);

        assertThrows(OrderFailure.class, () -> catalog.saveProduct(5L, product("ACTIVE")));
    }

    @Test
    void inactiveProductDoesNotRequirePublishedAssets() {
        CatalogRequest request = product("INACTIVE");
        when(mapper.lockProduct(5L)).thenReturn(Map.of("id", 5L, "category_id", 1L, "status", "ACTIVE"));
        when(mapper.updateProduct(5L, request)).thenReturn(1);

        assertEquals(5L, catalog.saveProduct(5L, request));

        verify(mapper, never()).primaryImageCount(anyLong());
        verify(mapper, never()).activeSkuCount(anyLong());
    }

    @Test
    void duplicateProductCodeInDifferentCaseIsRejected() {
        CatalogRequest duplicate = product("ACTIVE");
        duplicate.setCode("EXIST");
        when(mapper.findProductCodeOwner("EXIST")).thenReturn(7L);

        assertThrows(OrderFailure.class, () -> catalog.saveProduct(null, duplicate));

        verify(mapper, never()).createProduct(any());
    }

    @Test
    void skuRequiresUniqueCodeAndTwoDecimalPrice() {
        CatalogRequest sku = new CatalogRequest();
        sku.setCode("SKU-1"); sku.setName("规格"); sku.setProductId(5L); sku.setCategoryId(1L);
        sku.setUnitPrice(new BigDecimal("12.30"));
        when(mapper.productCategory(5L)).thenReturn(1L);
        when(mapper.createSku(sku, Instant.EPOCH)).thenReturn(11L);

        assertEquals(11L, catalog.saveSku(null, sku));

        when(mapper.findSkuCodeOwner("SKU-1")).thenReturn(9L);
        assertThrows(OrderFailure.class, () -> catalog.saveSku(null, sku));
        sku.setUnitPrice(new BigDecimal("12.345"));
        assertThrows(OrderFailure.class, () -> catalog.saveSku(null, sku));
        sku.setUnitPrice(new BigDecimal("-1.00"));
        assertThrows(OrderFailure.class, () -> catalog.saveSku(null, sku));
    }

    @Test
    void categorySortOrderIsBounded() {
        CatalogRequest category = new CatalogRequest();
        category.setCode("HOME"); category.setName("家居"); category.setStatus("ACTIVE"); category.setSortOrder(-1);

        assertThrows(OrderFailure.class, () -> catalog.saveCategory(null, category));

        verify(mapper, never()).createCategory(any());
    }

    @Test
    void productQueryRejectsUnboundedPaginationAndReturnsTotal() {
        assertThrows(OrderFailure.class, () -> catalog.queryProducts(null, null, null, -1, 10));
        assertThrows(OrderFailure.class, () -> catalog.queryProducts(null, null, null, 0, 101));

        when(mapper.countProducts(any())).thenReturn(1L);
        when(mapper.listProducts(any())).thenReturn(List.of());

        PageVO<ProductAdminVO> page = catalog.queryProducts("100%", null, "ACTIVE", 0, 10);

        assertEquals(1L, page.total());
        assertEquals(10, page.limit());
    }

    private static CatalogRequest product(String status) {
        CatalogRequest request = new CatalogRequest();
        request.setCode("P-1"); request.setName("商品"); request.setCategoryId(1L); request.setStatus(status);
        return request;
    }
}
