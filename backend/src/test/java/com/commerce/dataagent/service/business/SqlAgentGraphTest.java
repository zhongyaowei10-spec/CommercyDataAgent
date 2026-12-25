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
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_agent_test",
    "spring.datasource.username=commerce_app", "spring.datasource.password=app-test",
    "commerce.knowledge.poll-delay=600000", "commerce.sql.enabled=true",
    "commerce.sql.url=jdbc:postgresql://127.0.0.1:15439/commerce_agent_test", "commerce.sql.username=commerce_query", "commerce.sql.password=query-test"
})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_AGENT_IT", matches = "true")
class SqlAgentGraphTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.commerce.dataagent.integration.chat.SqlIntentModel model;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.commerce.dataagent.integration.vector.SqlSchemaVectorIndex vectors;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.commerce.dataagent.integration.query.ReadOnlyQueryClient client;
    @Autowired com.commerce.dataagent.service.sql.SqlIndexService indexes;
    @Autowired com.commerce.dataagent.service.agent.AgentConversationService conversations;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.commerce.dataagent.mapper.AnalyticsMapper analytics;
    @Autowired com.commerce.dataagent.service.sql.SqlCatalogService catalogs;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.commerce.dataagent.service.sql.SqlKnowledgeService knowledgeRecall;
    private final java.util.List<Long> ids=new java.util.ArrayList<>();
    private final java.util.List<String> versions=new java.util.ArrayList<>();

    static com.commerce.dataagent.domain.dto.sql.SqlAgentResult ready(com.commerce.dataagent.domain.dto.sql.SqlCandidate c) {
        com.commerce.dataagent.domain.dto.sql.SqlAgentResult r=new com.commerce.dataagent.domain.dto.sql.SqlAgentResult();r.setProtocolVersion(2);r.setStatus(com.commerce.dataagent.domain.dto.sql.SqlGenerationStatus.READY);r.setCandidate(c);return r;
    }
    @BeforeEach void setup() {
        login("admin","ADMIN");
        org.mockito.Mockito.when(vectors.modelId()).thenReturn("sql-test");
        org.mockito.Mockito.when(vectors.dimensions()).thenReturn(64);
        org.mockito.Mockito.when(vectors.spaceId()).thenReturn("commerce_sql_test");
        org.mockito.Mockito.when(vectors.search(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.isNull(),org.mockito.ArgumentMatchers.anyInt())).thenAnswer(call->{
            com.commerce.dataagent.domain.po.KnowledgeBuildPO build=call.getArgument(0);java.util.List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> found=new java.util.ArrayList<>();
            for(com.commerce.dataagent.domain.entity.KnowledgeEntry entry:indexes.entries(catalogs.snapshot(analytics.activeVersion()))){
                if(java.util.Set.of("q_orders","q_skus","q_order_events").contains(entry.getTargetId())){com.commerce.dataagent.domain.vo.KnowledgeSearchVO v=new com.commerce.dataagent.domain.vo.KnowledgeSearchVO();v.setEntryId(entry.getEntryId());v.setVersion(build.getVersion());found.add(v);}
            }return found;});
        indexes.prepare("V1");
    }
    void login(String name,String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(name,"",List.of(new SimpleGrantedAuthority("ROLE_"+role))));
    }
    long start() {
        com.commerce.dataagent.domain.dto.agent.AgentStartRequest r=new com.commerce.dataagent.domain.dto.agent.AgentStartRequest(); r.setMode("SQL");
        long id=conversations.start(r).getId(); ids.add(id); return id;
    }
    com.commerce.dataagent.domain.vo.agent.AgentTurnVO ask(long id,String question) {
        com.commerce.dataagent.domain.dto.agent.AgentTurnRequest r=new com.commerce.dataagent.domain.dto.agent.AgentTurnRequest();r.setQuestion(question);return conversations.ask(id,r);
    }
    private static java.util.List<com.commerce.dataagent.domain.dto.sql.SqlParameter> pgParameters(Object... values) {
        java.util.List<com.commerce.dataagent.domain.dto.sql.SqlParameter> result=new java.util.ArrayList<>();
        for(Object value:values) {
            com.commerce.dataagent.domain.dto.sql.SqlParameter p=new com.commerce.dataagent.domain.dto.sql.SqlParameter();
            p.setType(value instanceof java.time.Instant ? com.commerce.dataagent.domain.dto.sql.SqlParameterType.INSTANT
                : value instanceof Long ? com.commerce.dataagent.domain.dto.sql.SqlParameterType.LONG : com.commerce.dataagent.domain.dto.sql.SqlParameterType.STRING);
            p.setValue(value.toString()); result.add(p);
        }
        return result;
    }
    @org.junit.jupiter.api.AfterEach void cleanup() {
        for(Long id:ids) {
            jdbc.update("DELETE FROM agent_sql_runs a USING agent_turns t WHERE a.turn_id=t.id AND t.conversation_id=?",id);
            jdbc.update("DELETE FROM agent_turns WHERE conversation_id=?",id);
            jdbc.update("DELETE FROM agent_conversations WHERE id=?",id);
        }
        for(String version:versions) {
            analytics.switchActive("V1");
            jdbc.update("DELETE FROM schema_release_indexes WHERE rule_version=?",version);
            jdbc.update("DELETE FROM schema_release_bindings WHERE release_version=?",version);
            jdbc.update("DELETE FROM knowledge_release_entries WHERE release_version=?",version);
            jdbc.update("DELETE FROM analytics_rules WHERE release_version=?",version);
            jdbc.update("DELETE FROM analytics_releases WHERE version=?",version);
        }
        SecurityContextHolder.clearContext();
    }
    @Test void sqlUsesExistingGraphAndHistoryDoesNotReexecute() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT id,total_amount FROM q_orders ORDER BY id");c.setCalculation("订单应付金额，非成功实付");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(ready(c));
        long id=start(); com.commerce.dataagent.domain.vo.agent.AgentTurnVO turn=ask(id,"列出订单编号及订单应付金额");
        assertEquals("QUERY",turn.getStatus(),turn.getMessage()+" / "+jdbc.queryForObject("SELECT snapshot_json->>'failureCode' FROM agent_turns WHERE id=?",String.class,turn.getId())); assertNotNull(turn.getSqlResult()); assertEquals("PG-S1",turn.getSchemaVersion());
        assertEquals(8,turn.getPath().size()); assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM agent_sql_runs WHERE turn_id=?",Integer.class,turn.getId()));
        assertNotNull(conversations.detail(id).getTurns().getFirst().getSqlResult());
        org.mockito.Mockito.verify(client,org.mockito.Mockito.times(1)).execute(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyLong());
    }
    @Test void maliciousCandidateNeverReachesDatabase() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();c.setRoute("QUERY");c.setSql("DELETE FROM q_orders");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(ready(c));
        assertEquals("RETRYABLE_FAILURE",ask(start(),"查询订单").getStatus());
        org.mockito.Mockito.verify(client,org.mockito.Mockito.never()).execute(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyLong());
    }
    @Test void rejectsWrongPublishedMetricAndSpoofedPublishedAlias() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT COALESCE(SUM(e.amount),0) AS value FROM q_order_events e WHERE e.event_type=? AND e.occurred_at>=? AND e.occurred_at<?");
        c.setParameters(pgParameters("REFUND",java.time.Instant.parse("2026-12-08T16:00:00Z"),java.time.Instant.parse("2026-12-09T16:00:00Z")));
        com.commerce.dataagent.domain.dto.sql.SqlMetricCheck m=new com.commerce.dataagent.domain.dto.sql.SqlMetricCheck();
        m.setColumn("value");m.setMetric("refundAmount");m.setStart(java.time.Instant.parse("2026-12-08T16:00:00Z"));m.setEnd(java.time.Instant.parse("2026-12-09T16:00:00Z"));c.setMetricChecks(List.of(m));
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(ready(c));
        assertEquals("RETRYABLE_FAILURE",ask(start(),"2026年12月9日实付金额").getStatus());
        c.setSql("SELECT stock_quantity AS paidAmount FROM q_skus");c.setParameters(com.commerce.dataagent.domain.rule.sql.SqlParameters.fromLegacy(List.of()));c.setMetricChecks(List.of());
        assertEquals("RETRYABLE_FAILURE",ask(start(),"当前库存").getStatus());
        org.mockito.Mockito.verify(client,org.mockito.Mockito.never()).execute(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyLong());
    }
    @Test void ownershipIsCheckedBeforeModel() {
        long id=start(); login("operator-a","OPERATOR");
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->ask(id,"查询订单"));
        org.mockito.Mockito.verifyNoInteractions(model);
    }

    @Test void paidOrderCountIsNotMisclassifiedAsPaidAmount() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT COUNT(DISTINCT e.order_id) AS value FROM q_order_events e WHERE e.event_type=? AND e.occurred_at>=? AND e.occurred_at<?");
        c.setParameters(pgParameters("PAYMENT",java.time.Instant.parse("2026-12-08T16:00:00Z"),java.time.Instant.parse("2026-12-09T16:00:00Z")));
        com.commerce.dataagent.domain.dto.sql.SqlMetricCheck m=new com.commerce.dataagent.domain.dto.sql.SqlMetricCheck();
        m.setColumn("value");m.setMetric("paidOrders");m.setStart(java.time.Instant.parse("2026-12-08T16:00:00Z"));m.setEnd(java.time.Instant.parse("2026-12-09T16:00:00Z"));c.setMetricChecks(List.of(m));
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(ready(c));
        com.commerce.dataagent.domain.vo.agent.AgentTurnVO turn=ask(start(),"2026年12月9日实付订单数");
        assertEquals("QUERY",turn.getStatus());assertEquals("单",turn.getSqlResult().columns().getFirst().unit());
    }

    @Test void incompletePaymentHistoryDoesNotInventNewCustomerOrRepurchaseMetrics() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT COUNT(*) AS value FROM q_customers");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(ready(c));
        assertEquals("MISSING_DATA",ask(start(),"本周新客和复购客户有多少").getStatus());
        org.mockito.Mockito.verify(client,org.mockito.Mockito.never()).execute(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyLong());
    }

    @Test void explicitlyExcludedProfitDoesNotBlockNetReceipts() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT SUM(CASE WHEN event_type=? THEN amount ELSE -amount END) AS netAmount FROM q_order_events");
        c.setParameters(com.commerce.dataagent.domain.rule.sql.SqlParameters.fromLegacy(List.of("PAYMENT")));c.setCalculation("净收款为成功支付减成功退款");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(ready(c));
        assertEquals("QUERY",ask(start(),"2026年12月1日至当前净收款额是多少，不是利润。").getStatus());
    }

    @Test void releaseSwitchDuringGenerationKeepsThisTurnAndAdvancesNextTurn() {
        String version="IT"+java.util.UUID.randomUUID();versions.add(version);
        jdbc.update("INSERT INTO analytics_releases(version) VALUES(?)",version);
        jdbc.update("INSERT INTO analytics_rules SELECT ?,metric_id,label,event_type,time_field,value_field,aggregation,operation,left_metric,right_metric,dataset,dimensions,sku_filter,category_filter FROM analytics_rules WHERE release_version='V1'",version);
        jdbc.update("INSERT INTO knowledge_release_entries SELECT ?,entry_id,knowledge_type,title,body,target_id,expected_intent FROM knowledge_release_entries WHERE release_version='V1'",version);
        jdbc.update("INSERT INTO schema_release_bindings VALUES(?,'PG-S1')",version);indexes.prepare(version);
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT id FROM q_orders ORDER BY id");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenAnswer(call->{analytics.switchActive(version);return ready(c);});
        long id=start();
        assertEquals("V1",ask(id,"列出订单编号").getReleaseVersion());
        com.commerce.dataagent.domain.vo.agent.AgentTurnVO next=ask(id,"再次列出订单编号");
        assertEquals("QUERY",next.getStatus());assertEquals(version,next.getReleaseVersion());
        assertEquals("V1",conversations.detail(id).getTurns().getFirst().getReleaseVersion());
    }

    @Test void modelFailureRetryAppendsOnceKeepsAsOfAndRechecksOwnership() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT id FROM q_orders ORDER BY id");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("test outage")).thenReturn(ready(c));
        long id=start();com.commerce.dataagent.domain.vo.agent.AgentTurnVO failed=ask(id,"列出订单编号");
        assertEquals("RETRYABLE_FAILURE",failed.getStatus());
        com.commerce.dataagent.domain.vo.agent.AgentTurnVO retry=conversations.retry(id,failed.getId());
        assertEquals("QUERY",retry.getStatus());assertEquals(failed.getSqlAsOf(),retry.getSqlAsOf());
        assertEquals(retry.getId(),conversations.retry(id,failed.getId()).getId());
        assertEquals(2,conversations.detail(id).getTurns().size());
        login("operator-b","OPERATOR");org.mockito.Mockito.clearInvocations(model);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->conversations.retry(id,failed.getId()));
        org.mockito.Mockito.verifyNoInteractions(model);
    }
}
