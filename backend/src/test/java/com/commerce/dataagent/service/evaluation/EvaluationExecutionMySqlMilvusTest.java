package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.integration.chat.*;
import com.commerce.dataagent.integration.evaluation.*;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.mapper.evaluation.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(classes=CommerceApplication.class,properties={
    "commerce.chat.model=eval-test","commerce.knowledge.poll-delay=600000",
    "commerce.milvus.host=127.0.0.1","commerce.milvus.port=${COMMERCE_TEST_MILVUS_PORT:19559}"})
@ActiveProfiles({"demo","agent-model-test","knowledge-index-test"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named="COMMERCE_BUSINESS_IT",matches="true")
class EvaluationExecutionMySqlMilvusTest {
    static final String ID=UUID.randomUUID().toString().replace("-","").substring(0,16);
    static final String CONTROL="eval_control_"+ID, FACTS="eval_facts_"+ID, QUERY="eval_"+ID+"_query", USER="eq_"+ID;
    static final String BASE="jdbc:mysql://127.0.0.1:"+System.getenv().getOrDefault("COMMERCE_BUSINESS_MYSQL_PORT","13329")+"/";
    static final String HASH="a".repeat(64);
    static final Instant AS_OF=Instant.parse("2026-12-12T04:00:00Z");
    @Autowired EvaluationBaselineRegistryService registry;
    @Autowired EvaluationExecutionService execution;
    @Autowired EvaluationDatasetService datasets;
    @Autowired EvaluationRunMapper runs;
    @Autowired EvaluationRunSampleMapper samples;
    @Autowired EvaluationAttemptMapper attempts;
    @Autowired EvaluationCaseMapper cases;
    @Autowired EvaluationExecutionLinkMapper links;
    @Autowired EvaluationRetrievalRecordMapper retrievals;
    @Autowired AgentConversationMapper liveConversations;
    @Autowired AnalyticsMapper liveAnalytics;
    @Autowired io.milvus.client.MilvusServiceClient milvus;
    @MockitoSpyBean TestSqlIntentModel model;
    @MockitoSpyBean TestChatAgentModel chat;
    final JsonMapper json=JsonMapper.builder().build();

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) throws Exception {
        try(Connection root=DriverManager.getConnection(BASE,"root","root-test");Statement ddl=root.createStatement()){
            ddl.execute("CREATE DATABASE "+CONTROL+" CHARACTER SET utf8mb4");
            ddl.execute("CREATE DATABASE "+FACTS+" CHARACTER SET utf8mb4");
            ddl.execute("CREATE DATABASE "+QUERY+" CHARACTER SET utf8mb4");
            Flyway.configure().dataSource(BASE+FACTS,"root","root-test").locations("classpath:db/migration","classpath:db/demo").load().migrate();
            ddl.execute("CREATE TABLE "+FACTS+".evaluation_dataset_manifest(singleton_id INT PRIMARY KEY,descriptor JSON NOT NULL)");
            ddl.execute("CREATE USER '"+USER+"'@'%' IDENTIFIED BY 'eval-query-test'");
            String source=Files.readString(Path.of("../scripts/provision-query.sql"));
            java.util.regex.Matcher views=java.util.regex.Pattern.compile("VIEW commerce_query\\.(q_[a-z_]+) AS SELECT (.*?) FROM commerce\\.([a-z_]+);").matcher(source);
            int count=0;
            while(views.find()){
                ddl.execute("CREATE SQL SECURITY DEFINER VIEW "+QUERY+"."+views.group(1)+" AS SELECT "+views.group(2)+" FROM "+FACTS+"."+views.group(3));
                count++;
            }
            if(count!=13){throw new IllegalStateException("隔离视图数不符。");}
            ddl.execute("GRANT SELECT ON "+QUERY+".* TO '"+USER+"'@'%'");
        }
        try(EvaluationSessionProvider seed=new EvaluationSessionProvider(BASE+FACTS,"root","root-test",
                List.of(EvaluationRuntimeFixtureMapper.class,AgentFixtureMapper.class),List.of())){
            EvaluationRuntimeFixtureMapper fixture=seed.mapper(EvaluationRuntimeFixtureMapper.class);
            fixture.schema(QUERY);fixture.manifest("{\"sha256\":\""+HASH+"\"}");
            fixture.release("V2");fixture.rules("V2");fixture.entries("V2");fixture.binding("V2");
            AgentFixtureMapper orders=seed.mapper(AgentFixtureMapper.class);
            orders.order("EVAL-318");orders.items("EVAL-318");orders.payment("EVAL-318");
        }
        registry.add("spring.datasource.url",()->BASE+CONTROL+"?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true");
        registry.add("spring.datasource.username",()->"root");registry.add("spring.datasource.password",()->"root-test");
        registry.add("commerce.evaluation.baselines.test.metadata-url",()->BASE+FACTS);
        registry.add("commerce.evaluation.baselines.test.metadata-username",()->"root");
        registry.add("commerce.evaluation.baselines.test.metadata-password",()->"root-test");
        registry.add("commerce.evaluation.baselines.test.query-url",()->BASE+QUERY);
        registry.add("commerce.evaluation.baselines.test.query-username",()->USER);
        registry.add("commerce.evaluation.baselines.test.query-password",()->"eval-query-test");
        registry.add("commerce.evaluation.baselines.test.manifest-hash",()->HASH);
        registry.add("commerce.evaluation.baselines.test.schema-version",()->"S1");
    }

    @BeforeEach void prepare() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        EvaluationRuntimeService runtime=registry.runtime("test");
        registry.prepareIndexes("test","V1");
        registry.prepareIndexes("test","V2");
        registry.register("test",HASH);
        clearInvocations(model,chat);
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}

    @AfterAll void cleanup() throws Exception {
        if (registry != null) {
            EvaluationRuntimeService runtime=registry.runtime("test");
            List<String> collections=List.of(runtime.vectors.collectionName(),runtime.schemaVectors.collectionName());
            registry.close();
            for (String collection:collections) {
                assertTrue(collection.matches("eval_[a-f0-9]{24}_.*"));
                milvus.dropCollection(io.milvus.param.collection.DropCollectionParam.newBuilder().withCollectionName(collection).build());
            }
        }
        assertTrue(CONTROL.matches("eval_control_[a-f0-9]{16}"));
        assertTrue(FACTS.matches("eval_facts_[a-f0-9]{16}"));
        assertTrue(QUERY.matches("eval_[a-f0-9]{16}_query"));
        try(Connection root=DriverManager.getConnection(BASE,"root","root-test");Statement ddl=root.createStatement()){
            ddl.execute("DROP DATABASE IF EXISTS "+QUERY);ddl.execute("DROP DATABASE IF EXISTS "+FACTS);
            ddl.execute("DROP DATABASE IF EXISTS "+CONTROL);ddl.execute("DROP USER IF EXISTS '"+USER+"'@'%'");
        }
    }

    private long[] task(String mode,boolean onlySql,String rule) {
        return task(mode,onlySql,false,rule);
    }

    private long[] task(String mode,boolean onlySql,boolean resultOnly,String rule) {
        EvaluationDatasetRequest request=new EvaluationDatasetRequest();
        request.setName("runtime");request.setRuleVersion(rule);request.setChangeReason("隔离验收");
        EvaluationVersionVO version=datasets.create(request);
        EvaluationCaseRequest sample=new EvaluationCaseRequest();
        sample.setCaseKey("paid");sample.setQuestion("本周实付金额是多少？");sample.setExpectedBehavior(onlySql?"SQL_GENERATED":"QUERY");sample.setSplit("HOLDOUT");
        sample.setDefinition(json.readTree("""
            {"mode":"FULL_AGENT","knowledgeVersion":"V1","schemaVersion":"S1",
             "referenceAnswer":"REFERENCE_ONLY_SECRET",
             "baseline":{"id":"test","hash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","asOf":"2026-12-12T04:00:00Z","timeZone":"Asia/Shanghai"},
             "reference":{"sql":"SELECT SUM(amount) AS value FROM order_events","parameters":[],
                "columns":[{"name":"value","type":"DECIMAL","unit":"CNY"}],"rows":[["318.00"]],"ordered":false,"scale":2,"roundingMode":"HALF_UP"}}
            """));
        ((tools.jackson.databind.node.ObjectNode)sample.getDefinition()).put("knowledgeVersion",rule);
        if(onlySql || resultOnly){((tools.jackson.databind.node.ObjectNode)sample.getDefinition()).set("outputPreference",
                json.readTree("{\"returnSql\":"+(!resultOnly)+",\"returnQueryResult\":"+(!onlySql)+"}"));}
        EvaluationImportRequest incoming=new EvaluationImportRequest();incoming.setExpectedHash(version.getContentHash());incoming.setCases(List.of(sample));
        version=datasets.importCases(version.getId(),incoming);
        EvaluationVersionActionRequest approval=new EvaluationVersionActionRequest();approval.setExpectedHash(version.getContentHash());
        version=datasets.publish(version.getId(),approval);
        EvaluationRunContext context=execution.prepare(version.getId(),"test",HASH,AS_OF,3,mode);
        EvaluationRun run=new EvaluationRun();run.setDatasetVersionId(version.getId());run.setMode(mode);run.setStatus("RUNNING");
        run.setQualityStatus("INCOMPLETE");run.setBaselineId("test");run.setBaselineHash(HASH);run.setAsOf(AS_OF);
        run.setConfigJson(json.writeValueAsString(context));run.setRequestedBy("admin");runs.insert(run);
        EvaluationRunSample row=new EvaluationRunSample();row.setRunId(run.getId());row.setDatasetVersionId(version.getId());
        row.setCaseId(cases.list(version.getId()).getFirst().getId());row.setStatus("PENDING");samples.insert(row);
        EvaluationAttempt attempt=new EvaluationAttempt();attempt.setRunId(run.getId());attempt.setSampleId(row.getId());attempt.setKind("EXECUTION");
        attempt.setAttemptNo(1);attempt.setStatus("PENDING");attempt.setSnapshotJson("{}");attempts.insert(attempt);
        return new long[]{run.getId(),row.getId(),attempt.getId(),version.getId()};
    }

    @Test void retrievalOnlyCallsNoModelsAndCreatesNoConversation(){
        long[] ids=task("RETRIEVAL_ONLY",false,"V1");
        EvaluationExecutionResult result=execution.execute(ids[0],ids[1],ids[2]);
        assertNull(result.answer());assertEquals(0,result.modelCalls());assertTrue(result.retrievalRecordCount()>=4);
        verifyNoInteractions(model,chat);
        assertTrue(liveConversations.list(5).isEmpty());
        assertNull(links.find(ids[2]).get("conversation_id"));
        assertEquals("COMPLETED",attempts.findById(ids[2]).getStatus());
    }

    @Test void fullAndSqlOnlyUseRealGraphAndKeepHistoryOutOfLive(){
        for(boolean onlySql:List.of(false,true)){
            long[] ids=task("FULL_AGENT",onlySql,"V1");
            EvaluationExecutionResult result=execution.execute(ids[0],ids[1],ids[2]);
            assertEquals(onlySql?"SQL_GENERATED":"QUERY",result.answer().getStatus(),result.path().toString());
            assertNotNull(result.answer().getSql());
            if(onlySql){assertNull(result.answer().getSqlResult());}
            else{assertEquals("318.00",new java.math.BigDecimal(result.answer().getSqlResult().rows().getFirst().getFirst().toString()).setScale(2).toPlainString());}
            assertEquals(AS_OF,result.answer().getSqlAsOf());
            assertEquals(Instant.parse("2026-12-06T16:00:00Z"),result.answer().getConditions().getRangeStart());
            assertEquals(1,Collections.frequency(result.path(),"saveTurn"));
            Map<String,Object> link=links.find(ids[2]);
            assertNotNull(link.get("turn_id"));
            try(EvaluationSessionProvider inspect=new EvaluationSessionProvider(BASE+FACTS,"root","root-test",
                    List.of(EvaluationRuntimeFixtureMapper.class,AgentConversationMapper.class),List.of())){
                assertEquals(onlySql?0:1,inspect.mapper(EvaluationRuntimeFixtureMapper.class).executions(result.answer().getRunId()));
                long conversation=((Number)link.get("conversation_id")).longValue();
                long turn=((Number)link.get("turn_id")).longValue();
                String history=inspect.mapper(AgentConversationMapper.class).turn(conversation,turn).getSnapshotJson();
                assertFalse(history.contains("evaluationContext"));
                assertFalse(history.contains("REFERENCE_ONLY_SECRET"));
            }
            assertFalse(retrievals.forAttempt(ids[2]).isEmpty());
            EvaluationExecutionResult cached=execution.execute(ids[0],ids[1],ids[2]);
            assertEquals(result.answer().getRunId(),cached.answer().getRunId());
            assertEquals(result.answer().getStatus(),cached.answer().getStatus());
        }
        assertTrue(liveConversations.list(5).isEmpty());
        verify(model,times(2)).generate(any());
        org.mockito.ArgumentCaptor<com.commerce.dataagent.domain.dto.sql.SqlModelInput> input=org.mockito.ArgumentCaptor.forClass(com.commerce.dataagent.domain.dto.sql.SqlModelInput.class);
        verify(model,times(2)).generate(input.capture());
        assertFalse(json.writeValueAsString(input.getAllValues()).contains("REFERENCE_ONLY_SECRET"));
        for(com.commerce.dataagent.domain.dto.sql.SqlModelInput captured:input.getAllValues()){
            assertTrue(captured.task().getHistory().isEmpty());
        }
    }

    @Test void resultOnlyExecutesButDoesNotExposeSql() {
        long[] ids=task("FULL_AGENT",false,true,"V1");
        EvaluationExecutionResult result=execution.execute(ids[0],ids[1],ids[2]);
        assertEquals("QUERY",result.answer().getStatus());
        assertNull(result.answer().getSql());assertNull(result.answer().getSqlParameters());
        assertNotNull(result.answer().getSqlResult());
        assertFalse(attempts.findById(ids[2]).getSnapshotJson().contains("SELECT "));
        assertNotNull(links.find(ids[2]).get("turn_id"));
    }

    @Test void publicationDuringModelKeepsPinnedRuleAndModelContext() {
        long[] ids=task("FULL_AGENT",false,"V1");
        EvaluationRuntimeService runtime=registry.runtime("test");
        doAnswer(invocation -> {
            com.commerce.dataagent.domain.dto.sql.SqlModelInput input=invocation.getArgument(0);
            assertEquals("V1",input.task().getReleaseVersion());
            runtime.analytics.switchActive("V2");
            return invocation.callRealMethod();
        }).when(model).generate(any());
        try {
            EvaluationExecutionResult result=execution.execute(ids[0],ids[1],ids[2]);
            assertEquals("QUERY",result.answer().getStatus());
            assertEquals("V1",result.answer().getReleaseVersion());
            assertEquals("V2",runtime.analytics.activeVersion());
            assertEquals("V1",liveAnalytics.activeVersion());
        } finally {runtime.analytics.switchActive("V1");}
    }

    @Test void schemaToolUsesAuthorizedProjectionAndDoesNotSaveRawRequests() {
        long[] ids=task("FULL_AGENT",false,"V1");
        java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(invocation -> {
            if(calls.incrementAndGet()==1){
                com.commerce.dataagent.domain.dto.sql.SqlModelInput visible=invocation.getArgument(0);
                String requestedTable=null;
                for(String table:registry.runtime("test").catalogs.snapshot("V1").tables().keySet()){
                    if(!visible.catalog().tables().containsKey(table)){requestedTable=table;break;}
                }
                assertNotNull(requestedTable);
                com.commerce.dataagent.domain.dto.sql.SqlAgentResult request=new com.commerce.dataagent.domain.dto.sql.SqlAgentResult();
                request.setProtocolVersion(2);
                request.setStatus(com.commerce.dataagent.domain.dto.sql.SqlGenerationStatus.NEED_TOOL);
                request.setToolRequests(List.of(new com.commerce.dataagent.domain.dto.sql.SqlToolRequest("PRIVATE_TOOL_REQUEST_ID",
                    com.commerce.dataagent.domain.dto.sql.SqlToolRequest.SCHEMA,
                    new com.commerce.dataagent.domain.dto.sql.SqlToolRequest.Arguments(null,null,null,List.of(requestedTable),List.of()))));
                return request;
            }
            return invocation.callRealMethod();
        }).when(model).generate(any());
        EvaluationExecutionResult result=execution.execute(ids[0],ids[1],ids[2]);
        assertEquals("QUERY",result.answer().getStatus());
        assertEquals(1,result.toolCalls());assertEquals(2,result.modelCalls());
        List<EvaluationRetrievalRecord> trace=retrievals.forAttempt(ids[2]);
        assertTrue(trace.stream().anyMatch(r -> "TOOL".equals(r.getPhase()) && "AUTHORIZED_SCHEMA".equals(r.getSource())));
        String saved=json.writeValueAsString(trace);
        assertFalse(saved.contains("PRIVATE_TOOL_REQUEST_ID"));
        assertFalse(saved.contains("previousCandidate"));
        assertFalse(saved.contains("sqlValidationFeedback"));
    }

    @Test void changedFactsDuringExecutionCannotProduceCompletedSample() {
        long[] ids=task("FULL_AGENT",false,"V1");
        try(EvaluationSessionProvider fixture=new EvaluationSessionProvider(BASE+FACTS,"root","root-test",
                List.of(EvaluationRuntimeFixtureMapper.class),List.of())){
            doAnswer(invocation -> {
                fixture.mapper(EvaluationRuntimeFixtureMapper.class).amount(new java.math.BigDecimal("319"));
                return invocation.callRealMethod();
            }).when(model).generate(any());
            try {
                assertThrows(IllegalStateException.class,()->execution.execute(ids[0],ids[1],ids[2]));
                assertEquals("ERROR",attempts.findById(ids[2]).getStatus());
                assertEquals("ERROR",samples.findById(ids[1]).getStatus());
                assertNotNull(links.find(ids[2]).get("agent_run_id"));
            } finally {
                fixture.mapper(EvaluationRuntimeFixtureMapper.class).amount(new java.math.BigDecimal("318"));
            }
        }
    }

    @Test void candidateRunsWithoutActivationAndChangedFactsFailBeforeModel(){
        String live=liveAnalytics.activeVersion();
        long[] ids=task("FULL_AGENT",false,"V2");
        EvaluationExecutionResult result=execution.execute(ids[0],ids[1],ids[2]);
        assertEquals("V2",result.answer().getReleaseVersion());
        assertEquals("V1",registry.runtime("test").analytics.activeVersion());
        assertEquals(live,liveAnalytics.activeVersion());
        clearInvocations(model,chat);
        EvaluationRuntimeService runtime=registry.runtime("test");
        try(EvaluationSessionProvider fixture=new EvaluationSessionProvider(BASE+FACTS,"root","root-test",List.of(EvaluationRuntimeFixtureMapper.class),List.of())){
            fixture.mapper(EvaluationRuntimeFixtureMapper.class).amount(new java.math.BigDecimal("319"));
            try{
                assertThrows(IllegalStateException.class,()->execution.prepare(ids[3],"test",HASH,AS_OF,3,"FULL_AGENT"));
                assertThrows(IllegalStateException.class,()->registry.register("test",HASH));
                verifyNoInteractions(model,chat);
            } finally {fixture.mapper(EvaluationRuntimeFixtureMapper.class).amount(new java.math.BigDecimal("318"));}
        }
        assertThrows(IllegalArgumentException.class,()->registry.register("missing",HASH));
        assertThrows(IllegalArgumentException.class,()->registry.register("test","b".repeat(64)));
    }
}
