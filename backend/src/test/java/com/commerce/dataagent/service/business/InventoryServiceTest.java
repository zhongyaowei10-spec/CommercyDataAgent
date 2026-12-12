package com.commerce.dataagent.service.business;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.exception.OrderFailure;
import java.util.List;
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
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = CommerceApplication.class, properties = {
    "spring.datasource.url=jdbc:mysql://127.0.0.1:13319/commerce?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
    "spring.datasource.username=commerce", "spring.datasource.password=commerce-test",
    "commerce.knowledge.poll-delay=600000"
})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_BUSINESS_IT", matches = "true")
@Transactional
class InventoryServiceTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean(name="knowledgeMilvusClient")
    io.milvus.client.MilvusServiceClient milvus;
    @Autowired InventoryService inventory;
    @Autowired CatalogService catalog;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void login() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", "", List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
    }

    @Test
    void adjustmentWritesExactlyOneMovementAndReplaysSameKey() {
        inventory.adjust(1, 10, "REPLENISH", "补货", "stock-test-1");
        inventory.adjust(1, 10, "REPLENISH", "补货", "stock-test-1");
        assertEquals(30, jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE sku_id=1 AND idempotency_key='stock-test-1'", Integer.class));
        assertThrows(OrderFailure.class, () -> inventory.adjust(1, 11, "REPLENISH", "补货", "stock-test-1"));
    }

    @Test
    void refusesNegativeStockAndIntegerOverflowBeforeWriting() {
        assertThrows(OrderFailure.class, () -> inventory.adjust(1, -21, "COUNT", "盘点", "stock-negative"));
        assertThrows(OrderFailure.class, () -> inventory.adjust(1, Integer.MAX_VALUE, "REPLENISH", "补货", "stock-overflow"));
        assertEquals(20, jdbc.queryForObject("SELECT stock_quantity FROM skus WHERE id=1", Integer.class));
    }

    @Test
    void catalogCreatesOpeningAndKeepsCategoryCopiesConsistent() {
        com.commerce.dataagent.domain.dto.business.CatalogRequest p = new com.commerce.dataagent.domain.dto.business.CatalogRequest();
        p.setCode("CATALOG-P"); p.setName("测试商品"); p.setCategoryId(1L);
        long product = catalog.saveProduct(null,p);
        com.commerce.dataagent.domain.dto.business.CatalogRequest r = new com.commerce.dataagent.domain.dto.business.CatalogRequest();
        r.setCode("CATALOG-S"); r.setName("测试规格"); r.setProductId(product); r.setUnitPrice(new java.math.BigDecimal("12.30"));
        long sku = catalog.saveSku(null,r);
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE sku_id=? AND movement_type='OPENING'",Integer.class,sku));
        p.setCategoryId(2L); catalog.saveProduct(product,p);
        assertEquals(2,jdbc.queryForObject("SELECT category_id FROM skus WHERE id=?",Integer.class,sku));
        p.setStatus("INACTIVE"); catalog.saveProduct(product,p);
        assertThrows(OrderFailure.class,()->catalog.lockForCheckout(List.of(sku)));
    }

    @Test
    void preventsCustomerAdjustment() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "customer-a", "", List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> inventory.adjust(1, 1, "REPLENISH", "补货", "stock-denied"));
    }
}
