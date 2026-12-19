package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.EvaluationCase;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.mapper.evaluation.EvaluationCaseMapper;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 临时 MySQL schema 验证真实事务、版本保护与并发审核。 */
@SpringBootTest(classes=EvaluationDatasetMySqlTest.Application.class, webEnvironment=SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named="COMMERCE_BUSINESS_IT", matches="true")
@ActiveProfiles("evaluation-dataset-it")
class EvaluationDatasetMySqlTest {
    private static final String SCHEMA = "eval_datasets_" + UUID.randomUUID().toString().replace("-", "");
    private static final String BASE = "jdbc:mysql://127.0.0.1:" + System.getenv().getOrDefault("COMMERCE_BUSINESS_MYSQL_PORT", "13329") + "/";
    @Autowired EvaluationDatasetService service;
    @MockitoSpyBean EvaluationCaseMapper cases;
    private final JsonMapper json = JsonMapper.builder().build();

    @Configuration(proxyBeanMethods=false)
    @Profile("evaluation-dataset-it")
    @EnableAutoConfiguration
    @MapperScan("com.commerce.dataagent.mapper.evaluation")
    @Import(EvaluationDatasetService.class)
    static class Application { }

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) throws Exception {
        try (Connection root = DriverManager.getConnection(BASE, "root", "root-test"); Statement ddl = root.createStatement()) {
            ddl.execute("CREATE DATABASE " + SCHEMA + " CHARACTER SET utf8mb4");
        }
        registry.add("spring.datasource.url", () -> BASE + SCHEMA + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "root-test");
    }

    @BeforeEach void admin() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @AfterAll static void dropSchema() throws Exception {
        assertTrue(SCHEMA.matches("eval_datasets_[a-f0-9]{32}"));
        try (Connection root = DriverManager.getConnection(BASE, "root", "root-test"); Statement ddl = root.createStatement()) {
            ddl.execute("DROP DATABASE IF EXISTS " + SCHEMA);
        }
    }

    private EvaluationVersionVO create() {
        EvaluationDatasetRequest request = new EvaluationDatasetRequest();
        request.setName("评测-" + UUID.randomUUID()); request.setRuleVersion("V1"); request.setChangeReason("旧口径");
        return service.create(request);
    }

    private EvaluationCaseRequest sample(String key) {
        EvaluationCaseRequest request = new EvaluationCaseRequest();
        request.setCaseKey(key); request.setQuestion("实付多少？"); request.setExpectedBehavior("QUERY"); request.setSplit("HOLDOUT");
        request.setDefinition(json.readTree("""
            {"mode":"FULL_AGENT","knowledgeVersion":"V1","schemaVersion":"S1",
             "relevantKnowledgeGroups":[["paid","paid-alias"],["paid-time"]],"requiredKnowledgeGroups":[["paid-time"]],
             "baseline":{"id":"golden-v1/core","hash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
               "asOf":"2026-12-12T04:00:00Z","timeZone":"Asia/Shanghai"},
             "reference":{"sql":"SELECT SUM(amount) AS value FROM order_events","parameters":[],
               "columns":[{"name":"value","type":"DECIMAL","unit":"CNY"}],"rows":[["1095.00"]],
               "ordered":false,"scale":2,"roundingMode":"HALF_UP"}}
            """));
        return request;
    }

    private EvaluationImportRequest batch(EvaluationVersionVO version, EvaluationCaseRequest... samples) {
        EvaluationImportRequest request = new EvaluationImportRequest();
        request.setExpectedHash(version.getContentHash()); request.setCases(List.of(samples));
        return request;
    }

    private EvaluationVersionActionRequest action(EvaluationVersionVO version) {
        EvaluationVersionActionRequest request = new EvaluationVersionActionRequest(); request.setExpectedHash(version.getContentHash()); return request;
    }

    @Test void publishesCopiesNewRuleAndKeepsOldStandardImmutable() {
        EvaluationVersionVO draft = create();
        EvaluationVersionVO filled = service.importCases(draft.getId(), batch(draft, sample("paid")));
        assertNotEquals(draft.getContentHash(), filled.getContentHash());
        assertTrue(service.validate(filled.getId()).valid());
        EvaluationVersionVO published = service.publish(filled.getId(), action(filled));
        assertEquals("PUBLISHED", published.getStatus()); assertEquals("admin", published.getReviewedBy()); assertNotNull(published.getReviewedAt());
        assertThrows(RuntimeException.class, () -> service.importCases(published.getId(), batch(published, sample("other"))));
        assertThrows(RuntimeException.class, () -> service.deleteDraft(published.getId(), published.getContentHash()));
        EvaluationVersionActionRequest copy = action(published); copy.setRuleVersion("V2"); copy.setChangeReason("下单日口径待审核");
        EvaluationVersionVO revised = service.copy(published.getId(), copy);
        assertEquals(published.getId(), revised.getSourceVersionId()); assertEquals(Integer.valueOf(2), revised.getVersionNo());
        assertFalse(service.validate(revised.getId()).valid());
        assertThrows(RuntimeException.class, () -> service.publish(revised.getId(), action(revised)));
        EvaluationCaseRequest approved = sample("paid");
        ((tools.jackson.databind.node.ObjectNode) approved.getDefinition()).put("knowledgeVersion", "V2");
        ((tools.jackson.databind.node.ArrayNode) approved.getDefinition().at("/reference/rows/0")).set(0, json.valueToTree("900.00"));
        EvaluationCaseMutationRequest edit = new EvaluationCaseMutationRequest(); edit.setExpectedHash(revised.getContentHash()); edit.setSample(approved);
        EvaluationVersionVO updated = service.saveCase(revised.getId(), "paid", edit);
        EvaluationVersionVO newStandard = service.publish(updated.getId(), action(updated));
        assertEquals("900.00", newStandard.getCases().getFirst().getDefinition().at("/reference/rows/0/0").asText());
        assertEquals("1095.00", service.read(published.getId()).getCases().getFirst().getDefinition().at("/reference/rows/0/0").asText());
        assertEquals(published.getContentHash(), service.read(published.getId()).getContentHash());
    }

    @Test void rejectsDuplicatesAndRollsBackMidBatchDatabaseFailure() {
        EvaluationVersionVO draft = create();
        assertFalse(service.preflight(draft.getId(), batch(draft, sample("x"), sample("X"))).valid());
        assertThrows(RuntimeException.class, () -> service.importCases(draft.getId(), batch(draft, sample("x"), sample("x"))));
        AtomicInteger inserts = new AtomicInteger();
        doAnswer(invocation -> {
            if (inserts.incrementAndGet() == 2) { throw new IllegalStateException("模拟第二条失败"); }
            return invocation.callRealMethod();
        }).when(cases).insert(any(EvaluationCase.class));
        assertThrows(RuntimeException.class, () -> service.importCases(draft.getId(), batch(draft, sample("x"), sample("y"))));
        assertTrue(service.read(draft.getId()).getCases().isEmpty());
        assertEquals(draft.getContentHash(), service.read(draft.getId()).getContentHash());
    }

    @Test void referencedDraftCannotBeDeletedAndItsCasesAreRolledBack() {
        EvaluationVersionVO empty = create();
        EvaluationVersionVO draft = service.importCases(empty.getId(), batch(empty, sample("old")));
        EvaluationVersionActionRequest copy = action(draft);
        copy.setRuleVersion("V1"); copy.setChangeReason("同口径副本");
        EvaluationVersionVO dependent = service.copy(draft.getId(), copy);
        com.commerce.dataagent.exception.EvaluationFailure conflict = assertThrows(
                com.commerce.dataagent.exception.EvaluationFailure.class,
                () -> service.deleteDraft(draft.getId(), draft.getContentHash()));
        assertEquals(409, conflict.getStatusCode().value());
        assertEquals(1, service.read(draft.getId()).getCases().size());
        assertEquals(draft.getContentHash(), service.read(draft.getId()).getContentHash());
        service.deleteDraft(dependent.getId(), dependent.getContentHash());
        service.deleteDraft(draft.getId(), draft.getContentHash());
        assertThrows(com.commerce.dataagent.exception.EvaluationFailure.class, () -> service.read(draft.getId()));
    }

    @Test void importsConvertedLegacyAssetWithOriginalContracts() throws Exception {
        String assetPath = System.getenv("COMMERCE_EVAL_ADMIN_IMPORT_PATH");
        org.junit.jupiter.api.Assumptions.assumeTrue(assetPath != null, "需先运行 admin_import.py 并设置导入包路径");
        tools.jackson.databind.JsonNode asset = json.readTree(java.nio.file.Files.readString(java.nio.file.Path.of(assetPath)));
        int count = 0;
        com.commerce.dataagent.domain.dto.evaluation.EvaluationCaseRequest selected = null;
        for (tools.jackson.databind.JsonNode dataset : asset.get("datasets")) {
            for (tools.jackson.databind.JsonNode node : dataset.get("cases")) {
                count++;
                if ("J01".equals(node.get("caseKey").asText())) {
                    selected = json.treeToValue(node, EvaluationCaseRequest.class);
                }
            }
        }
        assertEquals(100, count);
        int accepted = 0;
        List<String> blocked = new ArrayList<>();
        com.commerce.dataagent.domain.rule.evaluation.EvaluationDatasetRules validator =
                new com.commerce.dataagent.domain.rule.evaluation.EvaluationDatasetRules();
        for (tools.jackson.databind.JsonNode dataset : asset.get("datasets")) {
            for (tools.jackson.databind.JsonNode node : dataset.get("cases")) {
                EvaluationCaseRequest candidate = json.treeToValue(node, EvaluationCaseRequest.class);
                List<EvaluationValidationIssue> issues = validator.validate(List.of(candidate), dataset.get("ruleVersion").asText(), false);
                if (issues.isEmpty()) {
                    accepted++;
                } else {
                    blocked.add(candidate.getCaseKey() + ":" + issues.toString());
                }
            }
        }
        assertEquals(98, accepted);
        assertEquals(2, blocked.size());
        assertTrue(blocked.get(0).startsWith("A07:"));
        assertTrue(blocked.get(1).startsWith("A08:"));
        System.out.println("LEGACY_PREFLIGHT accepted=" + accepted + " blocked=A07,A08");
        assertNotNull(selected);
        EvaluationVersionVO version = create();
        EvaluationImportRequest request = batch(version, selected);
        assertTrue(service.preflight(version.getId(), request).valid());
        EvaluationVersionVO imported = service.importCases(version.getId(), request);
        assertEquals("1095.00", imported.getCases().getFirst().getDefinition().at("/reference/rows/0/0").asText());
        assertEquals(selected.getDefinition().get("sourceCase"), imported.getCases().getFirst().getDefinition().get("sourceCase"));
        assertFalse(service.validate(imported.getId()).valid());
        assertThrows(RuntimeException.class, () -> service.publish(imported.getId(), action(imported)));
        EvaluationVersionActionRequest revision = action(imported);
        revision.setRuleVersion("V2"); revision.setChangeReason("新口径复核");
        EvaluationVersionVO copied = service.copy(imported.getId(), revision);
        String pending = copied.getCases().getFirst().getDefinition().get("reviewRequired").toString();
        assertTrue(pending.contains("LEGACY_IMPORT_REVIEW"));
        assertTrue(pending.contains("RULE_VERSION_CHANGED"));
        assertFalse(service.preflight(imported.getId(), batch(imported, selected)).valid());
    }

    @Test void staleHashCannotOverwriteAndConcurrentPublicationOnlySucceedsOnce() throws Exception {
        EvaluationVersionVO draft = create();
        EvaluationVersionVO filled = service.importCases(draft.getId(), batch(draft, sample("x")));
        assertThrows(RuntimeException.class, () -> service.importCases(draft.getId(), batch(draft, sample("y"))));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2); CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> attempts = new ArrayList<>();
            for (int i=0;i<2;i++) {
                attempts.add(pool.submit(() -> {
                    admin(); ready.countDown(); assertTrue(start.await(10, TimeUnit.SECONDS));
                    try { service.publish(filled.getId(), action(filled)); return true; }
                    catch (com.commerce.dataagent.exception.EvaluationFailure conflict) {
                        assertEquals(409, conflict.getStatusCode().value()); return false;
                    } finally { clear(); }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS)); start.countDown();
            int published = 0;
            for (Future<Boolean> attempt : attempts) { if (attempt.get(15, TimeUnit.SECONDS)) { published++; } }
            assertEquals(1, published);
        } finally { start.countDown(); pool.shutdownNow(); }
        assertEquals("PUBLISHED", service.read(filled.getId()).getStatus());
    }
}
