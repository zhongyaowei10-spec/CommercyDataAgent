package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.vo.agent.*;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import java.util.List;
import java.util.concurrent.*;
import java.time.Instant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 只连接任务专用容器；显式启用，真实 MySQL 和 Milvus，模型与向量为标注的测试替身。 */
@SpringBootTest(classes=com.commerce.dataagent.CommerceApplication.class, properties = {
    "spring.datasource.url=jdbc:mysql://127.0.0.1:${COMMERCE_TEST_MYSQL_PORT:13309}/commerce?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
    "spring.datasource.username=commerce", "spring.datasource.password=${COMMERCE_TEST_MYSQL_PASSWORD:commerce-local}",
    "commerce.sql.enabled=true", "commerce.sql.url=jdbc:mysql://127.0.0.1:${COMMERCE_TEST_MYSQL_PORT:13309}/commerce_query", "commerce.sql.username=commerce_query", "commerce.sql.password=query-test",
    "commerce.milvus.host=127.0.0.1", "commerce.milvus.port=${COMMERCE_TEST_MILVUS_PORT:19539}"
})
@ActiveProfiles({"demo", "knowledge-index-test", "agent-model-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_AGENT_IT", matches="true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AgentMySqlMilvusTest {
    @org.springframework.beans.factory.annotation.Value("${COMMERCE_TEST_MILVUS_PORT:19539}")
    private int milvusPort;
    @Autowired AgentConversationService conversations;
    @Autowired AgentIndexService indexes;
    @Autowired AgentConversationMapper mapper;
    @Autowired com.commerce.dataagent.service.sql.SqlIndexService sqlIndexes;
    @MockitoSpyBean com.commerce.dataagent.integration.query.ReadOnlyQueryClient queryClient;
    @MockitoSpyBean AnalyticsService analytics;
    @Autowired AgentFixtureMapper fixture;
    @Autowired com.commerce.dataagent.service.knowledge.KnowledgeDraftService drafts;
    @Autowired com.commerce.dataagent.service.knowledge.KnowledgeBuildService builds;
    @Autowired KnowledgeMapper knowledge;
    @Autowired com.commerce.dataagent.integration.vector.KnowledgeVectorIndex vectors;

    @BeforeAll void prepareIndex() {
        login("admin", "ADMIN");
        assertEquals("INDEXED", indexes.prepareActive().get("status"));sqlIndexes.prepare("V1");
    }
    @BeforeEach void operator() { login("operator-a", "OPERATOR"); }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void clarificationOnlyChangesMetricAndHistoricalSnapshotSurvivesLaterTurns() {
        AgentStartRequest start = new AgentStartRequest();
        AgentConditions initial = new AgentConditions();
        initial.setRangeStart(Instant.parse("2020-01-01T00:00:00Z"));
        initial.setRangeEnd(Instant.parse("2020-01-02T00:00:00Z"));
        start.setInitialConditions(initial);
        long id = conversations.start(start).getId();
        AgentTurnVO clarify = ask(id, "销售额是多少");
        assertEquals("CLARIFY", clarify.getStatus());
        assertTrue(clarify.getPendingFields().contains("metric"));
        AgentTurnVO answer = ask(id, "按实付");
        assertEquals("QUERY", answer.getStatus());
        assertEquals(initial.getRangeStart(), answer.getConditions().getRangeStart());
        assertEquals(0, total(answer).signum());
        assertEquals(8, answer.getPath().size());
        assertFalse(answer.getEvidence().isEmpty());
        ask(id, "本周家居实付多少");
        AgentTurnVO old = conversations.detail(id).getTurns().get(1);
        assertEquals(initial.getRangeStart(), old.getConditions().getRangeStart());
        assertEquals(total(answer), total(old));
        AgentConversationVO empty = conversations.start(new AgentStartRequest());
        assertNull(empty.getConfirmed().getRangeStart());
        assertNull(empty.getConfirmed().getCategoryId());
    }

    @Test
    void queryFailureDoesNotChangeConfirmedConditionsAndRetryIsAppendOnlyAndIdempotent() {
        long id = conversations.start(new AgentStartRequest()).getId();
        AgentTurnVO success = ask(id, "本周家居实付多少");
        doThrow(new org.springframework.dao.QueryTimeoutException("private SQL")).when(queryClient).execute(any(), anyLong());
        AgentTurnVO failure = ask(id, "2020-01-01 实付");
        assertEquals("RETRYABLE_FAILURE", failure.getStatus());
        assertNull(failure.getDashboard());
        assertEquals(success.getConditions().getRangeStart(), conversations.detail(id).getConfirmed().getRangeStart());
        doCallRealMethod().when(queryClient).execute(any(), anyLong());
        AgentTurnVO retried = conversations.retry(id, failure.getId());
        assertEquals("QUERY", retried.getStatus());
        assertEquals(failure.getId(), retried.getRetryOf());
        assertEquals(failure.getConditions().getRangeStart(), retried.getConditions().getRangeStart());
        assertEquals(retried.getId(), conversations.retry(id, failure.getId()).getId());
        assertEquals(3, conversations.detail(id).getTurns().size());
        assertEquals("RETRYABLE_FAILURE", conversations.detail(id).getTurns().get(1).getStatus());
    }

    @Test
    void explanationMissingDataModelFailureAndOwnershipHaveSeparateOutcomes() {
        long id = conversations.start(new AgentStartRequest()).getId();
        assertEquals("EXPLAIN", ask(id, "退款金额按哪一天算").getStatus());
        assertEquals("MISSING_DATA", ask(id, "昨天转化率是多少").getStatus());
        assertEquals("RETRYABLE_FAILURE", ask(id, "模型超时").getStatus());
        clearInvocations(analytics);
        login("operator-b", "OPERATOR");
        assertThrows(AccessDeniedException.class, () -> conversations.detail(id));
        assertThrows(AccessDeniedException.class, () -> ask(id, "本周实付"));
        verifyNoInteractions(analytics);
    }

    @Test
    void conversationClaimRejectsConcurrentWriterUntilTokenReleased() {
        long id = conversations.start(new AgentStartRequest()).getId();
        Long owner = mapper.ownerId("operator-a");
        assertEquals(1, mapper.claim(id, owner, "test-run-one"));
        assertEquals(0, mapper.claim(id, owner, "test-run-two"));
        assertEquals(0, mapper.release(id, "test-run-two"));
        assertEquals(1, mapper.release(id, "test-run-one"));
        assertEquals(1, mapper.claim(id, owner, "test-run-two"));
        assertEquals(1, mapper.release(id, "test-run-two"));
    }

    @Test
    void realMilvusFiltersCandidatesAndReopenedInitialIndexAndQueriesReconcile318And258() {
        String number = "AGT-" + java.util.UUID.randomUUID();
        fixture.order(number); fixture.items(number); fixture.payment(number);
        try {
            long id = conversations.start(new AgentStartRequest()).getId();
            AgentTurnVO all = ask(id, "2026-12-09 实付");
            assertEquals(0, new java.math.BigDecimal("318.00").compareTo(total(all)));
            AgentTurnVO home = ask(id, "只看家居，按天展开");
            assertEquals(0, new java.math.BigDecimal("258.00").compareTo(total(home)));
            AgentTurnVO quantity = ask(id, "销量几件");
            assertEquals(0, new java.math.BigDecimal("2").compareTo(total(quantity)));
            assertEquals(0, new java.math.BigDecimal("2").compareTo(new java.math.BigDecimal(quantity.getSqlResult().rows().getFirst().getLast().toString())));
            AgentTurnVO week = ask(id, "本周家居实付多少");
            assertEquals(0, new java.math.BigDecimal("258").compareTo(total(week)));
            AgentTurnVO compared = ask(id, "和上周同期比");
            assertEquals("QUERY", compared.getStatus());
            assertEquals(week.getConditions().getRangeStart(), compared.getConditions().getRangeStart());
            assertNotNull(compared.getComparisonResult());
            assertTrue(compared.getComparisonParameters().contains(compared.getConditions().getRangeStart().minus(7, java.time.temporal.ChronoUnit.DAYS).toString()));
            login("admin", "ADMIN");
            com.commerce.dataagent.domain.vo.KnowledgeDraftVO draft = drafts.create();
            // 候选保留同版条目；额外别名用于验证普通会话不能读到它。
            com.commerce.dataagent.domain.entity.KnowledgeEntry alias = new com.commerce.dataagent.domain.entity.KnowledgeEntry();
            alias.setEntryId(java.util.UUID.randomUUID().toString());
            alias.setKnowledgeType("BUSINESS_ALIAS"); alias.setTitle("候选专用别名"); alias.setBody("候选实付");
            alias.setTargetId("paidAmount");
            knowledge.saveEntry(draft.getId(), alias);
            String candidate = builds.submit(draft.getId(), draft.getRevision()).getVersion();
            long deadline = System.nanoTime() + java.time.Duration.ofSeconds(30).toNanos();
            while (!"INDEXED".equals(knowledge.build(candidate).getStatus()) && System.nanoTime() < deadline) {
                builds.processNext();
                Thread.onSpinWait();
            }
            assertEquals("INDEXED", knowledge.build(candidate).getStatus());
            AgentTurnRequest trial = new AgentTurnRequest(); trial.setQuestion("2026-12-09 候选专用别名");
            AgentTurnVO trialAnswer = indexes.trial(candidate, trial);
            assertEquals(candidate, trialAnswer.getReleaseVersion());
            assertEquals("QUERY", trialAnswer.getStatus());
            login("operator-a", "OPERATOR");
            AgentTurnVO ordinary = ask(id, "2026-12-09 实付");
            assertEquals("V1", ordinary.getReleaseVersion());
            assertTrue(ordinary.getEvidence().stream().allMatch(item -> "V1".equals(item.getVersion())));
            assertThrows(AccessDeniedException.class, () -> indexes.trial(candidate, trial));
            // 新适配器没有进程内 store 缓存，验证重开后使用持久化初始索引身份仍能召回。
            io.milvus.client.MilvusServiceClient client = new io.milvus.client.MilvusServiceClient(
                    io.milvus.param.ConnectParam.newBuilder().withHost("127.0.0.1").withPort(milvusPort).build());
            com.commerce.dataagent.integration.vector.KnowledgeVectorIndex reopened =
                    new com.commerce.dataagent.integration.vector.KnowledgeVectorIndex(
                            client,
                            new com.commerce.dataagent.integration.embedding.TestKnowledgeEmbedding());
            try {
                com.commerce.dataagent.domain.po.KnowledgeBuildPO active = knowledge.releaseIndex("V1", vectors.modelId(), vectors.dimensions());
                List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> found =
                        reopened.search(active, "退款按哪天统计", "FIELD_DEFINITION", 8);
                assertFalse(found.isEmpty());
                assertTrue(found.stream()
                        .allMatch(item -> "V1".equals(item.getVersion()) && "FIELD_DEFINITION".equals(item.getKnowledgeType())));
            } finally {
                client.close();
            }
        } finally { fixture.remove(number); }
    }

    private java.math.BigDecimal total(AgentTurnVO turn){java.math.BigDecimal result=java.math.BigDecimal.ZERO;for(java.util.List<Object> row:turn.getSqlResult().rows()){result=result.add(new java.math.BigDecimal(row.getLast().toString()));}return result;}
    private AgentTurnVO ask(long id, String question) {
        AgentTurnRequest request = new AgentTurnRequest(); request.setQuestion(question);
        return conversations.ask(id, request);
    }
    private void login(String name, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(name, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
