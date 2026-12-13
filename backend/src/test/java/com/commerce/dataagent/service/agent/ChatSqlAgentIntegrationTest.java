package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.integration.chat.TestSqlIntentModel;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AgentTurn;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import com.commerce.dataagent.domain.vo.agent.*;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.sql.*;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真MySQL/只读连接/Milvus，明确使用测试模型和Embedding；不代表真实模型验收。 */
@SpringBootTest(classes=CommerceApplication.class,properties={
    "spring.datasource.url=jdbc:mysql://127.0.0.1:${COMMERCE_BUSINESS_MYSQL_PORT:13319}/commerce?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
    "spring.datasource.username=commerce","spring.datasource.password=commerce-test","commerce.knowledge.poll-delay=600000",
    "commerce.milvus.host=127.0.0.1","commerce.milvus.port=${COMMERCE_TEST_MILVUS_PORT:19549}",
    "commerce.sql.enabled=true","commerce.sql.url=jdbc:mysql://127.0.0.1:${COMMERCE_BUSINESS_MYSQL_PORT:13319}/commerce_query",
    "commerce.sql.username=commerce_query","commerce.sql.password=query-test"
})
@ActiveProfiles({"demo","agent-model-test","knowledge-index-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_BUSINESS_IT",matches="true")
class ChatSqlAgentIntegrationTest {
    @Autowired AgentConversationService conversations;
    @Autowired AgentIndexService knowledgeIndexes;
    @Autowired SqlIndexService sqlIndexes;
    @MockitoSpyBean SqlKnowledgeService sqlKnowledge;
    @MockitoSpyBean TestSqlIntentModel model;

    @ParameterizedTest
    @CsvSource({"true,false,0", "false,false,1", "false,true,2"})
    void longestPathSavesOnceAndExecutesOnlyValidatedStatements(boolean onlySql, boolean compare, int count) {
        prepare();
        sample();
        long id = start();
        // 固定一条初召回之外的证据，避免向量排序影响循环分支。结构工具仍读取真实授权目录。
        KnowledgeEntry extra = new KnowledgeEntry("extra-paid", "BUSINESS_ALIAS", "付款额", "实付金额",
                "paidAmount", null, true);
        doReturn(List.of(extra)).when(sqlKnowledge).searchBusinessKnowledge(eq("V1"), any());
        List<SqlModelInput> inputs = new ArrayList<>();
        doAnswer(invocation -> {
            SqlModelInput input = invocation.getArgument(0);
            inputs.add(input);
            if (inputs.size() == 1) {
                return requestBothTools();
            }
            SqlAgentResult response = (SqlAgentResult) invocation.callRealMethod();
            if (inputs.size() == 2) {
                SqlCandidate wrong = response.getCandidate();
                if (compare) {
                    wrong = wrong.getComparison();
                }
                wrong.setSql(wrong.getSql().replace("e.occurred_at", "o.created_at"));
            }
            return response;
        }).when(model).generate(any());

        String question = "2026-12-09 家居实付";
        if (compare) {
            question += "和上周同期比";
        }
        AgentTurnVO turn = ask(id, question, onlySql ? true : null, onlySql ? false : null);
        assertEquals(onlySql ? "SQL_GENERATED" : "QUERY", turn.getStatus(), turn.getPath().toString());
        assertEquals(List.of(SqlLoopState.Phase.INITIAL, SqlLoopState.Phase.AFTER_TOOL, SqlLoopState.Phase.REPAIR),
                inputs.stream().map(SqlModelInput::phase).toList());
        assertEquals(2, inputs.get(1).toolResults().size());
        assertEquals(List.of("extra-paid"), inputs.get(1).toolResults().getFirst().evidenceIds());
        SqlValidationFeedback feedback = inputs.getLast().repairContext().feedback();
        assertEquals("METRIC_TIME_FIELD", feedback.getErrorCode());
        assertEquals(compare ? SqlValidationFeedback.Target.COMPARISON : SqlValidationFeedback.Target.CURRENT,
                feedback.getTarget());
        verify(sqlKnowledge).recall(any());
        verify(client, times(count)).execute(any(), anyLong());
        assertEquals(1, Collections.frequency(turn.getPath(), "saveTurn"));
        assertEquals(1, turns.turns(id).size());
        assertEquals(1, Collections.frequency(turn.getPath(), "executeRetrievalTool"));
        assertEquals(2, Collections.frequency(turn.getPath(), "validateSql"));
        assertNotNull(turn.getSql());
        if (onlySql) {
            assertNull(turn.getSqlResult());
        } else {
            assertEquals(0, new BigDecimal("258").compareTo(sum(turn.getSqlResult())));
        }
        if (compare) {
            assertEquals(List.of(1, 2), fixture.attempts(turn.getId()));
            assertNotNull(turn.getComparisonResult());
        }
        String snapshot = turns.turn(id, turn.getId()).getSnapshotJson();
        tools.jackson.databind.JsonNode loop = json.readTree(snapshot).get("sqlLoopState");
        assertEquals(3, loop.get("modelCallCount").asInt());
        assertEquals(2, loop.get("toolCallCount").asInt());
        assertEquals(1, loop.get("repairCount").asInt());
        assertFalse(loop.hasNonNull("terminationReason"));
        assertFalse(snapshot.contains("o.created_at>=?"));
    }

    @ParameterizedTest
    @CsvSource({"true,QUERY,2", "false,RETRYABLE_FAILURE,0"})
    void comparisonRepairValidatesBothBeforeExecution(boolean fix, String status, int executions) {
        prepare();
        long id = start();
        doAnswer(invocation -> {
            SqlModelInput input = invocation.getArgument(0);
            SqlAgentResult response = (SqlAgentResult) invocation.callRealMethod();
            if (input.phase() == SqlLoopState.Phase.INITIAL || !fix) {
                SqlCandidate comparison = response.getCandidate().getComparison();
                comparison.setSql(comparison.getSql().replace("SUM(", "AVG("));
            }
            return response;
        }).when(model).generate(any());

        AgentTurnVO turn = ask(id, "2026-12-09 家居实付和上周同期比", null, null);
        assertEquals(status, turn.getStatus());
        verify(model, times(2)).generate(any());
        verify(client, times(executions)).execute(any(), anyLong());
        assertEquals(1, turns.turns(id).size());
        assertEquals(1, Collections.frequency(turn.getPath(), "saveTurn"));
        assertEquals(1, Collections.frequency(turn.getPath(), "prepareSqlRepair"));
        String snapshot = turns.turn(id, turn.getId()).getSnapshotJson();
        assertFalse(snapshot.contains("AVG("));
        tools.jackson.databind.JsonNode loop = json.readTree(snapshot).get("sqlLoopState");
        assertEquals("COMPARISON", loop.get("lastValidationTarget").asString());
        if (fix) {
            assertEquals(List.of(1, 2), fixture.attempts(turn.getId()));
        } else {
            assertEquals("UNCHANGED_CANDIDATE", loop.get("terminationReason").asString());
            assertNull(turn.getSqlResult());
            assertNull(turn.getComparisonResult());
        }
    }

    @Test
    void emptyDailyRowsAreSuccessfulWithoutRepair() {
        prepare();
        long id = start();
        AgentTurnVO turn = ask(id, "2020-01-02 实付按天展开", null, null);
        assertEquals("QUERY", turn.getStatus());
        assertTrue(turn.getSqlResult().rows().isEmpty());
        verify(model).generate(any());
        verify(client).execute(any(), anyLong());
        assertEquals(1, Collections.frequency(turn.getPath(), "saveTurn"));
        assertEquals(1, turns.turns(id).size());
        assertFalse(turn.getPath().contains("prepareSqlRepair"));
        assertFalse(turn.getPath().contains("executeRetrievalTool"));
    }

    private SqlAgentResult requestBothTools() {
        SqlAgentResult result = new SqlAgentResult();
        result.setProtocolVersion(2);
        result.setStatus(SqlGenerationStatus.NEED_TOOL);
        result.setToolRequests(List.of(
                new SqlToolRequest("business", SqlToolRequest.BUSINESS,
                        new SqlToolRequest.Arguments("付款额", List.of("BUSINESS_ALIAS"), 3, null, null)),
                new SqlToolRequest("schema", SqlToolRequest.SCHEMA,
                        new SqlToolRequest.Arguments(null, null, null, List.of("q_orders"), List.of()))));
        return result;
    }

    @Test
    void retrievalToolReadsPublishedKnowledgeWithoutExecutingBusinessSql() {
        prepare();
        SqlToolRequest.Arguments args = new SqlToolRequest.Arguments("实付金额",
                List.of("METRIC_DEFINITION","FIELD_DEFINITION","QUESTION_EXAMPLE","BUSINESS_ALIAS"), 3, null, null);
        List<com.commerce.dataagent.domain.entity.KnowledgeEntry> hits = sqlKnowledge.searchBusinessKnowledge("V1", args);
        assertFalse(hits.isEmpty());
        assertTrue(hits.size() <= 3);
        for (com.commerce.dataagent.domain.entity.KnowledgeEntry hit : hits) {
            assertNotNull(hit.getEntryId());
            assertNull(hit.getExpectedIntent());
        }
        verify(client, never()).execute(any(), anyLong());
    }
    @Autowired AgentConversationMapper turns;
    @Autowired AgentFixtureMapper samples;
    @Autowired ChatSqlFixtureMapper fixture;
    @MockitoSpyBean ReadOnlyQueryClient client;
    @MockitoSpyBean AnalyticsMapper analytics;
    @MockitoSpyBean AnalyticsService dashboard;
    final List<Long> ids=new ArrayList<>();
    final JsonMapper json=JsonMapper.builder().build();
    String sample;
    void login(String name,String role){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(name,"",List.of(new SimpleGrantedAuthority("ROLE_"+role))));}
    @BeforeEach void operator(){login("operator-a","OPERATOR");}
    @AfterEach void cleanup(){
        analytics.switchActive("V1");
        for(Long id:ids){fixture.deleteAudits(id);fixture.deleteTurns(id);fixture.deleteConversation(id);}
        if(sample!=null){samples.remove(sample);}SecurityContextHolder.clearContext();
    }
    long start(){long id=conversations.start(new AgentStartRequest()).getId();ids.add(id);return id;}
    AgentTurnVO ask(long id,String question,Boolean sql,Boolean result){AgentTurnRequest r=new AgentTurnRequest();r.setQuestion(question);r.setReturnSql(sql);r.setReturnQueryResult(result);return conversations.ask(id,r);}
    void prepare(){login("admin","ADMIN");knowledgeIndexes.prepareActive();sqlIndexes.prepare("V1");login("operator-a","OPERATOR");clearInvocations(client,dashboard);}
    BigDecimal sum(SqlResult result){BigDecimal total=BigDecimal.ZERO;for(List<Object> row:result.rows()){total=total.add(new BigDecimal(row.getLast().toString()));}return total;}
    void sample(){sample="CHATSQL-"+UUID.randomUUID();samples.order(sample);samples.items(sample);samples.payment(sample);}
    @Test void chatAndMigrationNoBusinessDependencies() {
        assertEquals("YES",fixture.nullableRelease());assertEquals(1,fixture.releaseForeignKeys());
        long id=start();clearInvocations(analytics,client);
        AgentTurnVO greeting=ask(id,"你好",null,null);assertEquals("CHAT",greeting.getStatus());assertNull(greeting.getReleaseVersion());assertEquals(0,fixture.auditCount(greeting.getId()));
        verify(analytics,never()).activeVersion();verifyNoInteractions(client);
        AgentTurn legacy=new AgentTurn();legacy.setConversationId(id);legacy.setRunId(UUID.randomUUID().toString());legacy.setQuestion("旧问数");legacy.setReleaseVersion("V1");legacy.setStatus("QUERY");legacy.setDurationMs(0);
        legacy.setSnapshotJson("{\"message\":\"旧答案318\",\"route\":\"QUERY\"}");turns.insertTurn(legacy);
        assertEquals("旧答案318",conversations.detail(id).getTurns().getLast().getMessage());verifyNoInteractions(client);
    }
    @Test void onlySqlZeroExecutionResultOnlyHiddenAndDefaultReconcilesDashboard() {
        prepare();sample();long id=start();
        AgentTurnVO generated=ask(id,"2026-12-09 实付",true,false);
        assertEquals("SQL_GENERATED",generated.getStatus());assertNull(generated.getSqlResult());assertEquals(ExecutionStatus.NOT_EXECUTED,generated.getExecutionStatus());verify(client,never()).execute(any(),anyLong());
        assertEquals(List.of(1), fixture.attempts(generated.getId()));
        assertNull(fixture.audit(generated.getId()).get("executedAt"));assertNotNull(fixture.audit(generated.getId()).get("sqlText"));
        AgentTurnVO result=ask(id,"按实付",false,true);assertEquals("QUERY",result.getStatus());assertEquals(0,new BigDecimal("318").compareTo(sum(result.getSqlResult())));
        assertResultOnly(result);
        assertNotNull(fixture.audit(result.getId()).get("sqlText"));
        assertNull(result.getSql());assertNull(result.getSqlParameters());assertNull(result.getCalculation());verify(client,times(1)).execute(any(),anyLong());
        assertFalse(json.writeValueAsString(conversations.detail(id).getTurns().getLast()).contains("SELECT"));
        AgentTurnVO both=ask(id,"2026-12-09 实付",null,null);assertNotNull(both.getSql());assertEquals(0,sum(result.getSqlResult()).compareTo(sum(both.getSqlResult())));
        verifyNoInteractions(dashboard);
        BigDecimal expected=dashboard.queryAtVersion(AgentRoutingRules.query(json.convertValue(both.getConditions(),AgentConditions.class)),"V1").getMetrics().get("paidAmount");
        assertEquals(0,expected.compareTo(sum(both.getSqlResult())));
    }
    private void assertResultOnly(AgentTurnVO turn) {
        tools.jackson.databind.JsonNode body = json.valueToTree(turn);
        for (String name : List.of("sql", "sqlParameters", "comparisonSql", "comparisonParameters",
                "sqlValidationFeedback", "sqlAgentResult", "sqlLoopState", "sqlToolState")) {
            assertFalse(body.has(name), name);
        }
        assertFalse(body.toString().contains("SELECT "));
    }

    @Test void businessChatFollowupClearAndComparisonKeepConfirmedContext() {
        prepare();sample();long id=start();AgentTurnVO first=ask(id,"2026-12-09 家居实付",null,null);assertEquals("QUERY",first.getStatus());
        ask(id,"谢谢",null,null);AgentTurnVO daily=ask(id,"按天展开",null,null);
        assertEquals(1L,daily.getConditions().getCategoryId());assertEquals(first.getConditions().getRangeStart(),daily.getConditions().getRangeStart());assertEquals(0,new BigDecimal("258").compareTo(sum(daily.getSqlResult())));
        AgentTurnVO cleared=ask(id,"不限制品类",null,null);assertNull(cleared.getConditions().getCategoryId());assertEquals(0,new BigDecimal("318").compareTo(sum(cleared.getSqlResult())));
        AgentTurnVO compared=ask(id,"和上周同期比",null,null);assertEquals("QUERY",compared.getStatus());assertNotNull(compared.getComparisonResult());assertEquals(0,sum(compared.getComparisonResult()).signum());
        assertEquals(List.of(1, 2), fixture.attempts(compared.getId()));
        tools.jackson.databind.JsonNode snapshot = json.readTree(turns.turn(id, compared.getId()).getSnapshotJson());
        assertTrue(snapshot.hasNonNull("validatedSql"));
        assertTrue(snapshot.hasNonNull("comparisonSql"));
        assertEquals(1, snapshot.at("/sqlLoopState/modelCallCount").asInt());
        for (String key : List.of("sqlTask", "sqlCatalog", "sqlAgentResult", "sqlValidationFeedback", "chatContext")) {
            assertFalse(snapshot.has(key), key);
        }
        assertFalse(snapshot.at("/sqlCandidate").has("sql"));
        assertFalse(snapshot.at("/sqlLoopState").has("previousCandidateHash"));
        assertFalse(snapshot.at("/sqlToolState").has("pendingToolCalls"));
    }
    @Test void clarificationKeepsOnlySqlUntilCompletionThenAutoResets() {
        prepare();long id=start();
        AgentTurnVO clarify=ask(id,"2020-01-01 销售额",true,false);assertEquals("CLARIFY",clarify.getStatus());
        AgentTurnVO generated=ask(id,"按实付",null,null);assertEquals("SQL_GENERATED",generated.getStatus());assertFalse(generated.getOutputPreference().getReturnQueryResult());
        AgentTurnVO next=ask(id,"2020-01-01 实付",null,null);assertEquals("QUERY",next.getStatus());assertTrue(next.getOutputPreference().getReturnQueryResult());
    }
    @Test void retryPreservesPreferenceAsOfAndIsIdempotentWhileRulesChangeRejectsOldTask() {
        prepare();long id=start();ask(id,"2020-01-01 实付",null,null);
        doThrow(new IllegalStateException("private sql text")).when(client).execute(any(),anyLong());
        AgentTurnVO failed=ask(id,"2020-01-02 实付",false,true);assertEquals("RETRYABLE_FAILURE",failed.getStatus());assertFalse(failed.getMessage().contains("private"));
        doCallRealMethod().when(client).execute(any(),anyLong());clearInvocations(client);
        AgentTurnVO retried=conversations.retry(id,failed.getId());assertEquals("QUERY",retried.getStatus());assertEquals(failed.getSqlAsOf(),retried.getSqlAsOf());assertNull(retried.getSql());
        assertResultOnly(failed);
        assertResultOnly(retried);
        assertResultOnly(conversations.retry(id, failed.getId()));
        assertResultOnly(conversations.detail(id).getTurns().getLast());
        assertEquals(retried.getId(),conversations.retry(id,failed.getId()).getId());verify(client,times(1)).execute(any(),anyLong());
        doThrow(new IllegalStateException("timeout")).when(client).execute(any(),anyLong());AgentTurnVO another=ask(id,"2020-01-03 实付",null,null);doCallRealMethod().when(client).execute(any(),anyLong());
        String version="IT"+UUID.randomUUID();fixture.release(version);analytics.switchActive(version);clearInvocations(client);
        String oldHistory = json.writeValueAsString(conversations.detail(id).getTurns());
        assertEquals("规则已更新，请重新提问。",conversations.retry(id,another.getId()).getMessage());
        List<AgentTurnVO> after = conversations.detail(id).getTurns();
        assertEquals(oldHistory, json.writeValueAsString(after.subList(0, after.size() - 1)));
        verifyNoInteractions(client);
    }
}
