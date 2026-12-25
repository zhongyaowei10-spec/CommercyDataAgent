package com.commerce.dataagent.service.business;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.KnowledgeEntryRequest;
import com.commerce.dataagent.domain.dto.business.CatalogRequest;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.vo.KnowledgeDraftVO;
import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import com.commerce.dataagent.service.knowledge.KnowledgeDraftService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

/** 验证真实 MyBatis、PG 类型与后台返回契约，所有变更在用例事务中回滚。 */
@SpringBootTest(classes = CommerceApplication.class, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_business_test",
        "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
        "commerce.orders.expiry-enabled=false", "commerce.knowledge.poll-delay=600000"})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_BUSINESS_IT", matches = "true")
@Transactional
class PostgresBusinessMapperTest {
    @Autowired CatalogService catalog;
    @Autowired AccountMapper accounts;
    @Autowired AgentConversationMapper conversations;
    @Autowired KnowledgeDraftService drafts;

    @AfterEach
    void logout() { SecurityContextHolder.clearContext(); }

    @Test
    void generatedKeysMapAliasesAndDecimalPricesKeepApiContract() {
        login("operator-a", "OPERATOR");
        CatalogRequest category = request("分类");
        long categoryId = catalog.saveCategory(null, category);
        CatalogRequest product = request("商品");
        product.setCategoryId(categoryId);
        long productId = catalog.saveProduct(null, product);
        CatalogRequest sku = request("规格");
        sku.setProductId(productId);
        sku.setUnitPrice(new BigDecimal("9999999999.99"));
        long skuId = catalog.saveSku(null, sku);
        assertTrue(categoryId > 2 && productId > 2 && skuId > 2);
        Map<String, Object> found = null;
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) catalog.list().get("skus");
        for (Map<String, Object> row : rows) {
            if (((Number) row.get("id")).longValue() == skuId) { found = row; break; }
        }
        assertNotNull(found);
        assertEquals(productId, ((Number) found.get("productId")).longValue());
        assertEquals(categoryId, ((Number) found.get("categoryId")).longValue());
        assertEquals(0, sku.getUnitPrice().compareTo((BigDecimal) found.get("unitPrice")));
        Map<String, Object> opening = catalog.movements(skuId, 0).getFirst();
        assertTrue(opening.containsKey("sequenceNo"));
        assertTrue(opening.containsKey("stockDelta"));
        assertTrue(opening.containsKey("occurredAt"));
    }

    @Test
    void jsonbRoundTripPreservesNullAndLargeDecimalAndTimestamp() {
        AgentConversation conversation = new AgentConversation();
        conversation.setOwnerId(3);
        conversation.setInitialJson("{\"amount\":123456789012345678.99,\"missing\":null}");
        conversation.setConfirmedJson("{}");
        conversation.setPendingJson("[]");
        Instant before = Instant.now().minusSeconds(1);
        conversations.create(conversation);
        assertNotNull(conversation.getId());
        AgentConversation actual = conversations.owned(conversation.getId(), 3);
        JsonMapper json = JsonMapper.builder()
                .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
        assertEquals(0, new BigDecimal("123456789012345678.99").compareTo(
                json.readTree(actual.getInitialJson()).get("amount").decimalValue()));
        assertTrue(json.readTree(actual.getInitialJson()).get("missing").isNull());
        assertFalse(actual.getCreatedAt().isBefore(before));
        assertEquals(1, conversations.claim(conversation.getId(), 3, "pg-token"));
        assertEquals(1, conversations.complete(conversation.getId(), "pg-token", "{}", null, "[]"));
        assertNull(conversations.owned(conversation.getId(), 3).getDraftJson());
    }

    @Test
    void knowledgeDraftUpsertsKeepIdentityAndBooleanState() {
        login("admin", "ADMIN");
        KnowledgeDraftVO draft = drafts.create();
        KnowledgeEntryRequest entry = new KnowledgeEntryRequest();
        entry.setEntryId(UUID.randomUUID().toString());
        entry.setKnowledgeType("BUSINESS_ALIAS");
        entry.setTitle("首版 PG 别名");
        entry.setBody("用于验证参数化写入和更新");
        entry.setTargetId("paidAmount");
        entry.setRevision(draft.getRevision());
        KnowledgeDraftVO first = drafts.saveEntry(draft.getId(), entry);
        entry.setRevision(first.getRevision());
        entry.setEnabled(false);
        entry.setBody("更新后的口径");
        KnowledgeDraftVO second = drafts.saveEntry(draft.getId(), entry);
        int matches = 0;
        for (com.commerce.dataagent.domain.vo.KnowledgeEntryVO row : second.getEntries()) {
            if (entry.getEntryId().equals(row.getEntryId())) {
                matches++;
                assertFalse(row.getEnabled());
                assertEquals("更新后的口径", row.getBody());
            }
        }
        assertEquals(1, matches);
        com.commerce.dataagent.domain.dto.MetricRuleDTO metric = null;
        for (com.commerce.dataagent.domain.dto.MetricRuleDTO row : second.getRules()) {
            if ("paidAmount".equals(row.getMetricId())) { metric = row; break; }
        }
        assertNotNull(metric);
        metric.setTimeField("ORDER_CREATED_AT");
        metric.setCategoryFilter(1L);
        com.commerce.dataagent.domain.dto.KnowledgeRuleRequest update = new com.commerce.dataagent.domain.dto.KnowledgeRuleRequest();
        update.setRevision(second.getRevision()); update.setRule(metric);
        KnowledgeDraftVO updated = drafts.saveRule(draft.getId(), update);
        int metricMatches = 0;
        for (com.commerce.dataagent.domain.dto.MetricRuleDTO row : updated.getRules()) {
            if ("paidAmount".equals(row.getMetricId())) {
                metricMatches++;
                assertEquals("ORDER_CREATED_AT", row.getTimeField());
                assertEquals(1L, row.getCategoryFilter());
                assertNull(row.getSkuFilter());
            }
        }
        assertEquals(1, metricMatches);
    }

    @Test
    void asciiAccountLookupAndBusinessCodeUniquenessRemainCaseInsensitive() {
        assertTrue(accounts.findByUsername("ADMIN").isPresent());
        login("operator-a", "OPERATOR");
        CatalogRequest category = request("唯一分类");
        catalog.saveCategory(null, category);
        CatalogRequest duplicate = request("另一个分类");
        duplicate.setCode(category.getCode().toLowerCase(java.util.Locale.ROOT));
        assertThrows(DataIntegrityViolationException.class, () -> catalog.saveCategory(null, duplicate));
    }

    private static CatalogRequest request(String name) {
        CatalogRequest request = new CatalogRequest();
        request.setName(name);
        request.setCode("PG-" + UUID.randomUUID().toString().substring(0, 20));
        return request;
    }

    private static void login(String name, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                name, "", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
