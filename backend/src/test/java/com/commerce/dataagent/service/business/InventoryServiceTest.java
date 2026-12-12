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
    void databaseRejectsSecondOpeningAndWrongMovementKindEvenWithNewKeys() {
        org.springframework.dao.DataAccessException failure=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("INSERT INTO inventory_movements(sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,source_type,source_id,idempotency_key,actor_type,occurred_at) VALUES(1,100,'OPENING',20,0,0,20,0,0,'FIXTURE','duplicate','second-opening','SYSTEM',CURRENT_TIMESTAMP(6))"));
        assertEquals(3819,((java.sql.SQLException)failure.getMostSpecificCause()).getErrorCode());
    }
    @Test
    void databaseRejectsReserveThatActuallyChangesStock() {
        org.springframework.dao.DataAccessException failure=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("INSERT INTO inventory_movements(sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,order_id,source_type,source_id,idempotency_key,actor_type,occurred_at) VALUES(1,100,'RESERVE',10,0,20,30,0,0,1,'FIXTURE','bad','wrong-kind','SYSTEM',CURRENT_TIMESTAMP(6))"));
        assertEquals(3819,((java.sql.SQLException)failure.getMostSpecificCause()).getErrorCode());
    }

    @Test
    void inactiveCategoryAllowsExistingProductMaintenanceButNotNewSku() {
        jdbc.update("UPDATE categories SET active=FALSE WHERE id=1");
        com.commerce.dataagent.domain.dto.business.CatalogRequest product=new com.commerce.dataagent.domain.dto.business.CatalogRequest();
        product.setName("停用目录维护");product.setCategoryId(1L);product.setStatus("INACTIVE");
        assertDoesNotThrow(()->catalog.saveProduct(1L,product));
        // 使用另一项仍启用商品，确保阻止原因来自分类而非商品状态。
        jdbc.update("UPDATE products SET status='ACTIVE' WHERE id=1");
        com.commerce.dataagent.domain.dto.business.CatalogRequest sku=new com.commerce.dataagent.domain.dto.business.CatalogRequest();
        sku.setCode("INACTIVE-CAT-SKU");sku.setName("测试规格");sku.setProductId(1L);sku.setUnitPrice(java.math.BigDecimal.ONE);
        assertThrows(OrderFailure.class,()->catalog.saveSku(null,sku));
    }

    @Test
    void preventsCustomerAdjustment() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "customer-a", "", List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> inventory.adjust(1, 1, "REPLENISH", "补货", "stock-denied"));
    }
}
