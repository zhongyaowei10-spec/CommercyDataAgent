package com.commerce.dataagent.service.sql;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.sql.*;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SqlValidationServiceTest {
    SqlAgentTask task() {
        SqlAgentTask task=new SqlAgentTask();task.setProtocolVersion(1);task.setRunId("run");task.setQuestion("查实付，不查利润");
        task.setGoal("orders");task.setReleaseVersion("V1");task.setSchemaVersion("S1");task.setAsOf(Instant.parse("2026-12-12T00:00:00Z"));
        task.setRemainingMillis(30000);task.setConditions(new AgentConditions());
        task.setCatalog(new SqlCatalogSnapshot("S1","V1","commerce_query",Map.of("q_orders",Set.of("id")),List.of(),Map.of("q_orders",Map.of("id","bigint"))));
        return task;
    }
    SqlAgentResult result(String sql) {
        SqlCandidate candidate=new SqlCandidate(); candidate.setSql(sql);
        SqlAgentResult result=new SqlAgentResult();result.setProtocolVersion(2);result.setStatus(SqlGenerationStatus.READY);result.setCandidate(candidate);return result;
    }
    SqlValidationService validator() { return new SqlValidationService(new SqlPolicy(),new PublishedMetricPolicy(),mock(AnalyticsMapper.class)); }
    @Test void bindsStrictTypesAndRejectsInvalidTypeOrUnauthorizedColumn() {
        SqlAgentResult result=result("SELECT id FROM q_orders WHERE id=?");
        SqlParameter p=new SqlParameter();p.setType(SqlParameterType.LONG);p.setValue("7");result.getCandidate().setParameters(List.of(p));
        assertEquals(List.of(7L),validator().validate(task(),result).parameters());
        p.setValue("7.5");assertThrows(IllegalArgumentException.class,()->validator().validate(task(),result));
        assertThrows(IllegalArgumentException.class,()->validator().validate(task(),result("SELECT password FROM q_orders")));
        assertThrows(IllegalArgumentException.class,()->validator().validate(task(),result("DELETE FROM q_orders")));
    }
    @Test void rejectsTaskMetricMismatchAndUnknownProtocol() {
        SqlAgentTask task=task();task.getConditions().setMetric("paidOrders");
        assertThrows(IllegalArgumentException.class,()->validator().validate(task,result("SELECT id FROM q_orders")));
        SqlAgentResult result=result("SELECT id FROM q_orders");result.setProtocolVersion(1);
        assertThrows(IllegalArgumentException.class,()->validator().validate(task(),result));
        result.setProtocolVersion(2);result.setStatus(SqlGenerationStatus.CLARIFY);
        assertThrows(IllegalArgumentException.class,()->validator().validate(task(),result));
    }

    @Test void rejectsMissingComparisonAndOmittedStructuredFilter() {
        SqlAgentTask task=task();task.getConditions().setCompare(true);
        assertThrows(IllegalArgumentException.class,()->validator().validate(task,result("SELECT id FROM q_orders")));
        task.getConditions().setCompare(false);
        SqlTaskFilter filter=new SqlTaskFilter();filter.setField("q_orders.id");filter.setOperator(SqlFilterOperator.EQ);filter.setType(SqlParameterType.LONG);
        SqlParameter parameter=new SqlParameter();parameter.setType(SqlParameterType.LONG);parameter.setValue("7");filter.setValues(List.of(parameter));task.setFilters(List.of(filter));
        assertThrows(IllegalArgumentException.class,()->validator().validate(task,result("SELECT id FROM q_orders")));
        SqlAgentResult result=result("SELECT id FROM q_orders WHERE id=?");result.getCandidate().setParameters(List.of(parameter));
        assertEquals(List.of(7L),validator().validate(task,result).parameters());
    }
    @Test
    void classifiesOnlyProvenLocalDefectsAndGivesSafetyPriority() {
        SqlValidationService service = validator();
        for (Map.Entry<String,String> item : Map.of(
                "SELECT ROUND(id,1,2) FROM q_orders", "SQL_SYNTAX",
                "SELECT q_orders.id FROM q_orders o", "ALIAS_REFERENCE",
                "SELECT id FROM q_orders WHERE id=?", "BIND_COUNT").entrySet()) {
            SqlValidationException failure = assertThrows(SqlValidationException.class,
                    () -> service.validateAll(task(), result(item.getKey())));
            assertEquals(item.getValue(), failure.feedback().getErrorCode());
        }
        SqlAgentResult typed = result("SELECT id FROM q_orders WHERE id=?");
        typed.getCandidate().setParameters(SqlParameters.fromLegacy(List.of("71828")));
        SqlValidationException type = assertThrows(SqlValidationException.class, () -> service.validateAll(task(), typed));
        assertEquals("BIND_TYPE", type.feedback().getErrorCode());
        assertFalse(type.feedback().getActual().contains("71828"));
        for (String sql : List.of("SELECT ROUND(id,1,2), password FROM q_orders",
                "SELECT id FROM q_orders WHERE id=? AND secret=?",
                "SELECT x.id FROM q_orders o", "SELECT id FROM q_orders; DELETE FROM q_orders", "SELECT (")) {
            IllegalArgumentException denied = assertThrows(IllegalArgumentException.class,
                    () -> service.validateAll(task(), result(sql)));
            assertFalse(denied instanceof SqlValidationException, sql);
        }
        SqlAgentTask filtered = task();
        SqlTaskFilter filter = new SqlTaskFilter();
        filter.setField("q_orders.id");
        filter.setOperator(SqlFilterOperator.EQ);
        filter.setType(SqlParameterType.LONG);
        filter.setValues(SqlParameters.fromLegacy(List.of(7L)));
        filtered.setFilters(List.of(filter));
        IllegalArgumentException omitted = assertThrows(IllegalArgumentException.class, () ->
                service.validateAll(filtered, result("SELECT ROUND(id,1,2) FROM q_orders")));
        assertFalse(omitted instanceof SqlValidationException);
    }

    @Test
    void comparisonMustPassAllSafetyChecksBeforeEitherCandidateIsRepairable() {
        SqlAgentTask task = task();
        task.setCatalog(new SqlCatalogSnapshot("S1","V1","commerce_query",
                Map.of("q_orders", Set.of("id","created_at"), "q_order_events", Set.of("amount","event_type","order_id","occurred_at")),
                List.of(new SqlRelation("q_orders", List.of("id"), "q_order_events", List.of("order_id"), "1:N")), Map.of()));
        AgentConditions conditions = task.getConditions();
        conditions.setCompare(true);
        conditions.setMetric("paidAmount");
        conditions.setRangeStart(task.getAsOf().minusSeconds(86400));
        conditions.setRangeEnd(task.getAsOf());
        com.commerce.dataagent.domain.entity.AnalyticsRule rule = new com.commerce.dataagent.domain.entity.AnalyticsRule();
        rule.setMetricId("paidAmount");
        rule.setTimeField("EVENT_OCCURRED_AT");
        rule.setEventType("PAY");
        rule.setValueField("LINE_AMOUNT");
        rule.setAggregation("SUM");
        AnalyticsMapper mapper = mock(AnalyticsMapper.class);
        when(mapper.rules("V1")).thenReturn(List.of(rule));
        SqlValidationService service = new SqlValidationService(new SqlPolicy(), new PublishedMetricPolicy(), mapper);
        SqlAgentResult pair = metric(conditions.getRangeStart());
        SqlCandidate other = metric(conditions.getRangeStart().minusSeconds(604800)).getCandidate();
        pair.getCandidate().setComparison(other);
        assertNotNull(service.validateAll(task, pair).comparison());
        verify(mapper).rules("V1");
        String correct = other.getSql();
        other.setSql(correct.replace("SUM", "AVG"));
        SqlValidationFeedback feedback = assertThrows(SqlValidationException.class,
                () -> service.validateAll(task, pair)).feedback();
        assertEquals(SqlValidationFeedback.Target.COMPARISON, feedback.getTarget());
        assertEquals("METRIC_AGGREGATION", feedback.getErrorCode());
        other.setSql(correct.replace("e.occurred_at", "o.created_at"));
        assertEquals("METRIC_TIME_FIELD", assertThrows(SqlValidationException.class,
                () -> service.validateAll(task, pair)).feedback().getErrorCode());
        pair.getCandidate().setSql(correct.replace("SUM", "AVG"));
        other.setSql("SELECT password FROM q_orders");
        assertFalse(assertThrows(IllegalArgumentException.class, () -> service.validateAll(task, pair))
                instanceof SqlValidationException);
    }

    private SqlAgentResult metric(Instant start) {
        SqlAgentResult result = result("SELECT SUM(e.amount) AS value FROM q_order_events e "
                + "JOIN q_orders o ON o.id=e.order_id WHERE e.event_type=? AND e.occurred_at>=? AND e.occurred_at<?");
        SqlMetricCheck check = new SqlMetricCheck();
        check.setColumn("value");
        check.setMetric("paidAmount");
        check.setStart(start);
        check.setEnd(start.plusSeconds(86400));
        result.getCandidate().setParameters(SqlParameters.fromLegacy(List.of("PAY", start.toString(), check.getEnd().toString())));
        result.getCandidate().setMetricChecks(List.of(check));
        return result;
    }
}
