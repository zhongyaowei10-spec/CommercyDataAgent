package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.config.AgentGraphConfiguration;
import com.commerce.dataagent.domain.dto.agent.*;
import java.util.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.sql.*;
import java.time.Clock;
import java.time.Instant;
import com.commerce.dataagent.service.sql.SqlValidationService;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import static org.mockito.Mockito.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AgentGraphTest {
    @Test void realConditionalEdgesSaveEveryTerminalExactlyOnce() throws Exception {
        for(RouteDecision route:RouteDecision.values()) {
            AgentRunState input=new AgentRunState();input.setRoute(route);input.setOutputPreference(new OutputPreference(true,true,PreferenceSource.DEFAULT));
            AtomicInteger saves=new AtomicInteger();
            AgentRunState result=AgentGraphConfiguration.invoke(AgentGraphConfiguration.compile(s->{},s->{},s->{},s->{},
                    s -> s.getSqlLoopState().setNextStep(com.commerce.dataagent.domain.dto.sql.SqlLoopState.NextStep.VALIDATE),
                    s -> fail("不应调用工具"),s -> s.getSqlLoopState().setNextStep(SqlLoopState.NextStep.EXECUTE),s -> fail("不应修复"),s->{},s->{},s->saves.incrementAndGet()),input);
            List<String> expected=new ArrayList<>(List.of("loadContext","recognizeIntent","resolveTask"));
            if(route==RouteDecision.EXPLAIN){expected.add("retrieveKnowledge");}
            if(route==RouteDecision.QUERY){expected.addAll(List.of("delegateSqlAgent","validateSql","executeQuery"));}
            expected.addAll(List.of("composeAnswer","saveTurn"));
            assertEquals(expected,result.getPath(),route.name());assertEquals(1,saves.get());
        }
    }
    private SqlCandidate candidate(String sql, SqlParameterType type) {
        SqlCandidate candidate = new SqlCandidate();
        candidate.setSql(sql);
        candidate.setCalculation("不可信自由文本");
        SqlParameter parameter = new SqlParameter();
        parameter.setType(type);
        parameter.setValue("71828");
        candidate.setParameters(List.of(parameter));
        return candidate;
    }

    private AgentRunState repair(SqlCandidate second) throws Exception {
        AgentRunState run = new AgentRunState();
        run.setRoute(RouteDecision.QUERY);
        run.setOutputPreference(new OutputPreference(true,false,PreferenceSource.DEFAULT));
        run.setStartedNanos(System.nanoTime());
        SqlAgentTask task = new SqlAgentTask();
        task.setRunId("r");
        task.setProtocolVersion(1);
        task.setGoal("orders");
        task.setQuestion("订单");
        task.setConditions(new AgentConditions());
        task.setReleaseVersion("v");
        task.setSchemaVersion("s");
        task.setAsOf(Instant.now());
        task.setRemainingMillis(20000);
        task.setCatalog(new SqlCatalogSnapshot("s","v","db", Map.of("orders", Set.of("id")), List.of(),
                Map.of("orders",Map.of("id","bigint"))));
        run.setSqlTask(task);
        run.setResolved(task.getConditions());
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger saves = new AtomicInteger();
        ValidateSqlService validate = new ValidateSqlService(new SqlValidationService(
                new SqlPolicy(), new PublishedMetricPolicy(), mock(AnalyticsMapper.class)));
        AgentRunState terminal = AgentGraphConfiguration.invoke(AgentGraphConfiguration.compile(
                s -> {}, s -> {}, s -> {}, s -> {}, s -> {
                    int call = calls.incrementAndGet();
                    SqlAgentResult result = new SqlAgentResult();
                    result.setProtocolVersion(2);
                    result.setStatus(SqlGenerationStatus.READY);
                    SqlLoopState loop = s.getSqlLoopState();
                    if (call == 1) {
                        result.setCandidate(candidate("SELECT id FROM orders WHERE id = ?", SqlParameterType.STRING));
                    } else {
                        assertEquals(2, call);
                        assertEquals(SqlLoopState.Phase.REPAIR, loop.getPhase());
                        assertNull(s.getValidatedSql());
                        assertNull(s.getSqlAgentResult());
                        assertNull(s.getComparisonSql());
                        assertNull(loop.getPreviousCandidate().getCalculation());
                        assertNull(loop.getPreviousCandidate().getParameters().getFirst().getValue());
                        result.setCandidate(second);
                    }
                    loop.setGenerationCount(call);
                    loop.setModelCallCount(call);
                    loop.setNextStep(SqlLoopState.NextStep.VALIDATE);
                    s.setSqlAgentResult(result);
                }, s -> fail("不应调用工具"), validate::apply, new PrepareSqlRepairService(Clock.systemUTC())::apply,
                s -> fail("仅 SQL 不执行"), s -> {}, s -> saves.incrementAndGet()), run);
        assertEquals(2, calls.get());
        assertEquals(1, saves.get());
        assertEquals(1, Collections.frequency(terminal.getPath(), "prepareSqlRepair"));
        return terminal;
    }

    @Test
    void changingOnlyBoundValueIsNotAnUnchangedCandidate() {
        String sql = "SELECT id FROM orders WHERE id=?";
        SqlCandidate first = candidate(sql, SqlParameterType.LONG);
        SqlCandidate changed = candidate(sql, SqlParameterType.LONG);
        changed.getParameters().getFirst().setValue("71829");
        assertNotEquals(SqlRepairCandidate.fingerprint(first), SqlRepairCandidate.fingerprint(changed));
        assertNull(SqlRepairCandidate.redacted(changed).getParameters().getFirst().getValue());
    }

    @Test
    void repairFingerprintIncludesBoundTypesAndStopsOnRepeatedFailure() throws Exception {
        String formatted = " SELECT   id FROM orders WHERE id=? ";
        AgentRunState unchanged = repair(candidate(formatted, SqlParameterType.STRING));
        assertEquals("UNCHANGED_CANDIDATE", unchanged.getFailureCode());
        assertNull(unchanged.getValidatedSql());
        AgentRunState corrected = repair(candidate(formatted, SqlParameterType.LONG));
        assertEquals(RouteDecision.SQL_GENERATED, corrected.getRoute());
        assertEquals(List.of(71828L), corrected.getValidatedSql().parameters());
        AgentRunState failed = repair(candidate("SELECT id AS oid FROM orders WHERE id=?", SqlParameterType.STRING));
        assertEquals("REPAIR_EXHAUSTED", failed.getFailureCode());
        assertNull(failed.getSqlAgentResult());
    }
}
