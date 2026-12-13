package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.dto.KnowledgeRuleRequest;
import com.commerce.dataagent.domain.dto.MetricRuleDTO;
import com.commerce.dataagent.domain.dto.agent.AgentStartRequest;
import com.commerce.dataagent.domain.dto.agent.AgentTurnRequest;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.dto.KnowledgeEntryRequest;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeBuildVO;
import com.commerce.dataagent.domain.vo.KnowledgeDraftVO;
import com.commerce.dataagent.domain.vo.ReleaseActivationVO;
import com.commerce.dataagent.domain.vo.agent.AgentConversationVO;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.service.agent.AgentConversationService;
import com.commerce.dataagent.service.agent.AgentIndexService;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 只连接任务专用容器；显式启用，真实 MySQL 与 Milvus，模型为标注的测试替身。 */
@SpringBootTest(classes = com.commerce.dataagent.CommerceApplication.class, properties = {
    "spring.datasource.url=jdbc:mysql://127.0.0.1:${COMMERCE_TEST_MYSQL_PORT:13309}/commerce?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
    "spring.datasource.username=commerce", "spring.datasource.password=${COMMERCE_TEST_MYSQL_PASSWORD:commerce-local}",
    "commerce.sql.enabled=true", "commerce.sql.url=jdbc:mysql://127.0.0.1:${COMMERCE_TEST_MYSQL_PORT:13309}/commerce_query", "commerce.sql.username=commerce_query", "commerce.sql.password=query-test",
    "commerce.milvus.host=127.0.0.1", "commerce.milvus.port=${COMMERCE_TEST_MILVUS_PORT:19539}"
})
@ActiveProfiles({"demo", "knowledge-index-test", "agent-model-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_AGENT_IT", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReleaseActivationMySqlMilvusTest {
    @Autowired KnowledgeDraftService drafts;
    @Autowired KnowledgeBuildService builds;
    @Autowired ReleaseActivationService activations;
    @Autowired AgentConversationService conversations;
    @Autowired AgentIndexService indexes;
    @Autowired com.commerce.dataagent.service.sql.SqlIndexService sqlIndexes;
    @Autowired KnowledgeMapper knowledge;
    @Autowired AnalyticsMapper analytics;
    @MockitoSpyBean KnowledgeVectorIndex vectors;

    @BeforeAll
    void login() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        assertEquals("INDEXED", indexes.prepareActive().get("status"));sqlIndexes.prepare("V1");
    }

    @AfterAll
    void close() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void restore() {
        reset(vectors);
        analytics.switchActive("V1");
    }

    @Test
    void activationPublishesCandidateKnowledgeAndRulesTogether() {
        KnowledgeDraftVO draft = drafts.create();
        KnowledgeEntryRequest alias = entry("BUSINESS_ALIAS", "候选专用别名", "候选实付", null, true);
        alias.setRevision(draft.getRevision());
        draft = drafts.saveEntry(draft.getId(), alias);
        KnowledgeEntryRequest disabled = entry("BUSINESS_ALIAS", "停用候选别名", "不应召回", null, false);
        disabled.setRevision(draft.getRevision());
        draft = drafts.saveEntry(draft.getId(), disabled);
        KnowledgeRuleRequest change = new KnowledgeRuleRequest();
        change.setRevision(draft.getRevision());
        MetricRuleDTO rule = new MetricRuleDTO();
        rule.setMetricId("paidAmount");
        rule.setLabel("实付金额");
        rule.setEventType("PAYMENT");
        rule.setTimeField("ORDER_CREATED_AT");
        rule.setValueField("LINE_AMOUNT");
        rule.setAggregation("SUM");
        rule.setDataset("ORDER_ITEMS");
        change.setRule(rule);
        drafts.saveRule(draft.getId(), change);
        KnowledgeDraftVO edited = drafts.read(draft.getId());

        String version = builds.submit(edited.getId(), edited.getRevision()).getVersion();
        awaitIndexed(version);
        assertEquals("V1", analytics.activeVersion());

        ReleaseActivationVO activated = activations.activate(version);

        assertTrue(activated.isActive());
        assertEquals(version, analytics.activeVersion());
        assertEquals(version, activated.getActiveVersion());
        assertFalse(knowledge.exactAliases(version, "候选专用别名").isEmpty());
        assertTrue(knowledge.exactAliases(version, "停用候选别名").isEmpty());
        assertEquals("ORDER_CREATED_AT", ruleOf(version, "paidAmount").getTimeField());
        assertEquals("EVENT_OCCURRED_AT", ruleOf("V1", "paidAmount").getTimeField());
        assertNotNull(knowledge.build(version).getActivatedAt());
    }

    @Test
    void invisibleCandidateKeepsOldPointerAndRecordsReason() {
        KnowledgeDraftVO draft = drafts.create();
        KnowledgeEntryRequest alias = entry("BUSINESS_ALIAS", "不可见别名", "候选实付", null, true);
        alias.setRevision(draft.getRevision());
        drafts.saveEntry(draft.getId(), alias);
        KnowledgeDraftVO edited = drafts.read(draft.getId());
        String version = builds.submit(edited.getId(), edited.getRevision()).getVersion();
        awaitIndexed(version);
        doReturn(List.of()).when(vectors).search(any(), anyString(), any(), anyInt());

        AnalyticsFailure failure = assertThrows(AnalyticsFailure.class, () -> activations.activate(version));

        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals("V1", analytics.activeVersion());
        assertTrue(knowledge.build(version).getActivationError().contains("向量检索未命中"));
        assertFalse(knowledge.exactAliases("V1", "实付金额").isEmpty());
    }

    @Test
    void failedBuildRetryReusesVersionAndActivatesAfterRecovery() {
        KnowledgeDraftVO draft = drafts.create();
        KnowledgeEntryRequest alias = entry("BUSINESS_ALIAS", "重试候选别名", "候选实付", null, true);
        alias.setRevision(draft.getRevision());
        drafts.saveEntry(draft.getId(), alias);
        KnowledgeDraftVO edited = drafts.read(draft.getId());
        doThrow(new IllegalStateException("向量写入失败")).when(vectors).build(any(), anyList());
        String version = builds.submit(edited.getId(), edited.getRevision()).getVersion();
        builds.processNext();
        assertEquals("FAILED", knowledge.build(version).getStatus());

        AnalyticsFailure failure = assertThrows(AnalyticsFailure.class, () -> activations.activate(version));
        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals("V1", analytics.activeVersion());

        reset(vectors);
        KnowledgeBuildVO retried = builds.retry(version);
        assertEquals(version, retried.getVersion());
        awaitIndexed(version);
        assertTrue(knowledge.build(version).getAttempts() >= 2);
        assertEquals(version, knowledge.build(version).getVersion());
        assertTrue(knowledge.build(version).getIndexedCount() > 0);

        activations.activate(version);
        assertEquals(version, analytics.activeVersion());
    }

    @Test
    void inFlightTurnKeepsOldVersionWhenCandidateActivatesMidway() throws Exception {
        KnowledgeDraftVO draft = drafts.create();
        KnowledgeEntryRequest alias = entry("BUSINESS_ALIAS", "在途候选别名", "候选实付", null, true);
        alias.setRevision(draft.getRevision());
        draft = drafts.saveEntry(draft.getId(), alias);
        KnowledgeRuleRequest change = new KnowledgeRuleRequest();
        change.setRevision(draft.getRevision());
        MetricRuleDTO rule = new MetricRuleDTO();
        rule.setMetricId("paidAmount");
        rule.setLabel("实付金额");
        rule.setEventType("PAYMENT");
        rule.setTimeField("ORDER_CREATED_AT");
        rule.setValueField("LINE_AMOUNT");
        rule.setAggregation("SUM");
        rule.setDataset("ORDER_ITEMS");
        change.setRule(rule);
        drafts.saveRule(draft.getId(), change);
        KnowledgeDraftVO edited = drafts.read(draft.getId());
        String version = builds.submit(edited.getId(), edited.getRevision()).getVersion();
        awaitIndexed(version);

        AgentConversationVO conversation = conversations.start(new AgentStartRequest());
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            if ("inflight-turn".equals(Thread.currentThread().getName())) {
                blocked.countDown();
                if (!release.await(30, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("在途问数等待放行超时。");
                }
            }
            return invocation.callRealMethod();
        }).when(vectors).search(any(), anyString(), any(), anyInt());

        ExecutorService pool = Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "inflight-turn"));
        try {
            Future<AgentTurnVO> pending = pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                        "admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
                try {
                    return conversations.ask(conversation.getId(), turn("2026-12-09 实付多少"));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            assertTrue(blocked.await(30, TimeUnit.SECONDS), "问数应阻塞在知识召回");
            assertEquals("V1", analytics.activeVersion());

            // 在途轮次已经抓取 V1，发布 V2 不得改变该轮使用的版本。
            activations.activate(version);
            assertEquals(version, analytics.activeVersion());

            release.countDown();
            AgentTurnVO inFlight = pending.get(30, TimeUnit.SECONDS);
            assertEquals("V1", inFlight.getReleaseVersion());
            assertEquals("QUERY", inFlight.getStatus());

            AgentTurnVO next = conversations.ask(conversation.getId(), turn("2026-12-09 实付多少"));
            assertEquals(version, next.getReleaseVersion());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private AgentTurnRequest turn(String question) {
        AgentTurnRequest request = new AgentTurnRequest();
        request.setQuestion(question);
        return request;
    }

    private void awaitIndexed(String version) {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (!"INDEXED".equals(knowledge.build(version).getStatus()) && System.nanoTime() < deadline) {
            builds.processNext();
            Thread.onSpinWait();
        }
        assertEquals("INDEXED", knowledge.build(version).getStatus());
    }

    private AnalyticsRule ruleOf(String version, String metricId) {
        for (AnalyticsRule rule : analytics.rules(version)) {
            if (metricId.equals(rule.getMetricId())) {
                return rule;
            }
        }
        throw new AssertionError("缺少指标 " + metricId + " 于版本 " + version);
    }

    private KnowledgeEntryRequest entry(String type, String title, String body, String intent, boolean enabled) {
        KnowledgeEntryRequest entry = new KnowledgeEntryRequest();
        entry.setEntryId(UUID.randomUUID().toString());
        entry.setKnowledgeType(type);
        entry.setTitle(title);
        entry.setBody(body);
        entry.setTargetId("paidAmount");
        entry.setExpectedIntent(intent);
        entry.setEnabled(enabled);
        return entry;
    }
}
