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
    "commerce.knowledge.poll-delay=600000", "commerce.sql.enabled=true",
    "commerce.sql.url=jdbc:mysql://127.0.0.1:13319/commerce_query", "commerce.sql.username=commerce_query", "commerce.sql.password=query-test"
})
@ActiveProfiles({"demo", "agent-model-test", "knowledge-index-test"})
@EnabledIfEnvironmentVariable(named = "COMMERCE_BUSINESS_IT", matches = "true")
class SqlAgentGraphTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean(name="knowledgeMilvusClient") io.milvus.client.MilvusServiceClient milvus;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.commerce.dataagent.integration.chat.SqlIntentModel model;
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.commerce.dataagent.integration.vector.SqlSchemaVectorIndex vectors;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.commerce.dataagent.integration.query.ReadOnlyQueryClient client;
    @Autowired com.commerce.dataagent.service.sql.SqlIndexService indexes;
    @Autowired com.commerce.dataagent.service.agent.AgentConversationService conversations;
    @Autowired JdbcTemplate jdbc;
    private final java.util.List<Long> ids=new java.util.ArrayList<>();

    @BeforeEach void setup() {
        login("admin","ADMIN");
        org.mockito.Mockito.when(vectors.modelId()).thenReturn("sql-test");
        org.mockito.Mockito.when(vectors.dimensions()).thenReturn(64);
        org.mockito.Mockito.when(vectors.collectionName()).thenReturn("commerce_sql_test");
        org.mockito.Mockito.when(vectors.search(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.isNull(),org.mockito.ArgumentMatchers.anyInt())).thenReturn(java.util.List.of());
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
    @org.junit.jupiter.api.AfterEach void cleanup() {
        for(Long id:ids) {
            jdbc.update("DELETE a FROM agent_sql_runs a JOIN agent_turns t ON a.turn_id=t.id WHERE t.conversation_id=?",id);
            jdbc.update("DELETE FROM agent_turns WHERE conversation_id=?",id);
            jdbc.update("DELETE FROM agent_conversations WHERE id=?",id);
        }
        SecurityContextHolder.clearContext();
    }
    @Test void sqlUsesExistingGraphAndHistoryDoesNotReexecute() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();
        c.setRoute("QUERY");c.setSql("SELECT id,total_amount FROM q_orders ORDER BY id");c.setCalculation("订单应付金额，非成功实付");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(c);
        long id=start(); com.commerce.dataagent.domain.vo.agent.AgentTurnVO turn=ask(id,"列出订单编号及订单应付金额");
        assertEquals("QUERY",turn.getStatus()); assertNotNull(turn.getSqlResult()); assertEquals("S1",turn.getSchemaVersion());
        assertEquals(7,turn.getPath().size()); assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM agent_sql_runs WHERE turn_id=?",Integer.class,turn.getId()));
        assertNotNull(conversations.detail(id).getTurns().getFirst().getSqlResult());
        org.mockito.Mockito.verify(client,org.mockito.Mockito.times(1)).execute(org.mockito.ArgumentMatchers.any());
    }
    @Test void maliciousCandidateNeverReachesDatabase() {
        com.commerce.dataagent.domain.dto.sql.SqlCandidate c=new com.commerce.dataagent.domain.dto.sql.SqlCandidate();c.setRoute("QUERY");c.setSql("DELETE FROM q_orders");
        org.mockito.Mockito.when(model.generate(org.mockito.ArgumentMatchers.any())).thenReturn(c);
        assertEquals("CLARIFY",ask(start(),"查询订单").getStatus());
        org.mockito.Mockito.verify(client,org.mockito.Mockito.never()).execute(org.mockito.ArgumentMatchers.any());
    }
    @Test void ownershipIsCheckedBeforeModel() {
        long id=start(); login("operator-a","OPERATOR");
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->ask(id,"查询订单"));
        org.mockito.Mockito.verifyNoInteractions(model);
    }
}
