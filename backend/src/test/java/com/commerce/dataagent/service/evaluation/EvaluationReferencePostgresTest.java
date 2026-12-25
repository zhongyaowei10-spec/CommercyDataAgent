package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceContract;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import com.commerce.dataagent.domain.dto.sql.SqlColumn;
import com.commerce.dataagent.domain.dto.sql.SqlResult;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsRules;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationResultComparison;
import com.commerce.dataagent.domain.vo.AnalyticsDashboardVO;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationComparisonResult;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationReferenceResult;
import com.commerce.dataagent.integration.evaluation.EvaluationRegistryProperties;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.integration.vector.SqlSchemaVectorIndex;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真实隔离 PostgreSQL 中验证只读 MyBatis 参考查询、固定账本与同版共享指标交叉对账。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_EVAL_IT", matches = "true")
class EvaluationReferencePostgresTest {
    private static final String HASH = "b".repeat(64);
    private static final Instant AS_OF = Instant.parse("2026-12-12T04:00:00Z");
    private static final Instant RANGE_START = Instant.parse("2026-11-30T16:00:00Z");
    private final JsonMapper json = JsonMapper.builder().build();

    private EvaluationRuntimeService runtime;
    private String schema;

    @AfterEach void cleanup() {
        SecurityContextHolder.clearContext();
        if (runtime != null) {
            runtime.close();
            runtime = null;
        }
    }
    private String base() { return PgEvaluationTestSupport.BASE; }
    private void prepareSchema() throws Exception {
        schema="commerce_eval_reference_"+UUID.randomUUID().toString().replace("-","").substring(0,16);
        PgEvaluationTestSupport.create(schema);PgEvaluationTestSupport.facts(schema,HASH,true);
    }

    private EvaluationRegistryProperties.Baseline settings() {
        EvaluationRegistryProperties.Baseline settings = new EvaluationRegistryProperties.Baseline();
        settings.setMetadataUrl(base() + schema + "");
        settings.setMetadataUsername("commerce_app");
        settings.setMetadataPassword("app-test");
        settings.setQueryUrl(base() + schema + "");
        settings.setQueryUsername("commerce_eval_query");
        settings.setQueryPassword("eval-query-test");settings.setReferencePassword("reference-test");settings.setDatabase(schema);
        settings.setManifestHash(HASH);
        settings.setSchemaVersion("PG-S1");
        return settings;
    }

    private EvaluationRunContext context() {
        EvaluationRunContext context = new EvaluationRunContext();
        context.setDatasetVersionId(1L);
        context.setDatasetHash("a".repeat(64));
        context.setBaselineId("golden-core");
        context.setBaselineHash(HASH);
        context.setDataHash("c".repeat(64));
        context.setRuleVersion("V1");
        context.setSchemaVersion("PG-S1");
        context.setKnowledgeIndexVersion("V1");
        context.setEmbeddingId("embedding-test");
        context.setEmbeddingDimensions(64);
        context.setModelId("model-test");
        context.setPromptVersion("CHAT-SQL-PROMPT-2");
        context.setKnowledgeSpaceId("eval_knowledge");
        context.setSchemaSpaceId("eval_schema");
        context.setAsOf(AS_OF);
        context.setTimeZone("Asia/Shanghai");
        context.setTopK(5);
        context.setMode("FULL_AGENT");
        com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.identity(context);
        return context;
    }

    private String definition(String eventType, String resultColumn, String expectedAmount) {
        String sql = "SELECT COALESCE(SUM(i.unit_price*i.quantity),0) AS " + resultColumn
                + " FROM q_order_events e JOIN q_orders o ON o.id=e.order_id JOIN q_order_items i ON i.order_id=o.id"
                + " WHERE e.event_type = ? AND e.occurred_at >= ? AND e.occurred_at < ?";
        return """
                {"mode":"FULL_AGENT","knowledgeVersion":"V1","schemaVersion":"PG-S1",
                 "baseline":{"id":"golden-core","hash":"%s","asOf":"2026-12-12T04:00:00Z","timeZone":"Asia/Shanghai"},
                 "reference":{"sql":%s,
                   "parameters":[{"type":"STRING","value":"%s"},
                     {"type":"INSTANT","value":"2026-11-30T16:00:00Z"},
                     {"type":"INSTANT","value":"2026-12-12T04:00:00Z"}],
                   "columns":[{"name":"%s","type":"NEWDECIMAL","unit":"CNY"}],
                   "rows":[["%s"]],"ordered":false,"scale":2,"roundingMode":"HALF_UP"}}
                """.formatted(HASH, json.writeValueAsString(sql), eventType, resultColumn, expectedAmount);
    }

    @Test void referenceQueryAndSharedMetricCrossReconcileFixedLedger() throws Exception {
        prepareSchema();
        KnowledgeVectorIndex vectors = mock(KnowledgeVectorIndex.class);
        SqlSchemaVectorIndex schemaVectors = mock(SqlSchemaVectorIndex.class);
        runtime = new EvaluationRuntimeService(settings(), vectors, schemaVectors, null, null,
                Clock.fixed(AS_OF, ZoneOffset.UTC), "model-test", List.of());
        EvaluationBaselineRegistryService registry = mock(EvaluationBaselineRegistryService.class);
        when(registry.runtime("golden-core")).thenReturn(runtime);
        EvaluationReferenceService reference = new EvaluationReferenceService(registry);

        EvaluationRunContext context = context();
        EvaluationReferenceResult paid = reference.execute(context,
                json.readTree(definition("PAYMENT", "paidAmount", "1095.00")));
        assertEquals(EvaluationReferenceResult.SUCCESS, paid.getStatus(), String.valueOf(paid.getErrorCode()));
        assertEquals("paidAmount", paid.getColumns().getFirst().getName());
        assertEquals(0, new BigDecimal("1095.00").compareTo((BigDecimal) paid.getRows().getFirst().getFirst()));
        EvaluationReferenceResult refund = reference.execute(context,
                json.readTree(definition("REFUND", "refundAmount", "279.00")));
        assertEquals(EvaluationReferenceResult.SUCCESS, refund.getStatus(), String.valueOf(refund.getErrorCode()));
        assertEquals(0, new BigDecimal("279.00").compareTo((BigDecimal) refund.getRows().getFirst().getFirst()));
        String orderedDefinition = """
                {"mode":"FULL_AGENT","knowledgeVersion":"V1","schemaVersion":"PG-S1",
                 "baseline":{"id":"golden-core","hash":"%s","asOf":"2026-12-12T04:00:00Z","timeZone":"Asia/Shanghai"},
                 "reference":{"sql":"SELECT id, name FROM q_products ORDER BY id",
                   "parameters":[],
                   "columns":[{"name":"id","type":"LONGLONG","unit":null},
                     {"name":"name","type":"VAR_STRING","unit":null}],
                   "rows":[[1,"商品1"],[2,"商品2"],[3,"商品3"]],
                   "ordered":true,"scale":2,"roundingMode":"HALF_UP"}}
                """.formatted(HASH);
        EvaluationReferenceResult ordered = reference.execute(context, json.readTree(orderedDefinition));
        assertEquals(EvaluationReferenceResult.SUCCESS, ordered.getStatus(), String.valueOf(ordered.getErrorCode()));
        assertEquals(3, ordered.getRows().size());
        assertEquals("商品1", ordered.getRows().getFirst().get(1));

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", "", List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AnalyticsMapper mapper = runtime.metadata.mapper(AnalyticsMapper.class);
        Clock clock = Clock.fixed(AS_OF, ZoneOffset.UTC);
        AnalyticsService analytics = new AnalyticsService(mapper, new AnalyticsTimeRanges(clock), new AnalyticsRules(), clock);
        AnalyticsQuery query = new AnalyticsQuery();
        query.setMetric("paidAmount");
        query.setRangeStart(RANGE_START);
        query.setRangeEnd(AS_OF);
        AnalyticsDashboardVO dashboard = analytics.queryAtVersion(query, "V1");
        BigDecimal sharedPaid = dashboard.getMetrics().get("paidAmount");
        BigDecimal sharedRefund = dashboard.getMetrics().get("refundAmount");
        assertNotNull(sharedPaid);
        assertNotNull(sharedRefund);
        assertEquals(0, new BigDecimal("1095.00").compareTo(sharedPaid));
        assertEquals(0, new BigDecimal("279.00").compareTo(sharedRefund));

        EvaluationReferenceContract paidContract = EvaluationReferenceContract.from(
                json.readTree(definition("PAYMENT", "paidAmount", "1095.00")).get("reference"));
        EvaluationComparisonResult crossCheck = new EvaluationResultComparison().compare(paidContract,
                new SqlResult(List.of(new SqlColumn("paidAmount", "NEWDECIMAL", "CNY")),
                        List.of(List.of(sharedPaid)), false, AS_OF, 1));
        assertTrue(crossCheck.getResultMatch());
        assertTrue(crossCheck.getEndToEndPass());

        EvaluationReferenceContract refundContract = EvaluationReferenceContract.from(
                json.readTree(definition("REFUND", "refundAmount", "279.00")).get("reference"));
        EvaluationComparisonResult refundCheck = new EvaluationResultComparison().compare(refundContract,
                new SqlResult(List.of(new SqlColumn("refundAmount", "NEWDECIMAL", "CNY")),
                        List.of(List.of(sharedRefund)), false, AS_OF, 1));
        assertTrue(refundCheck.getResultMatch());
    }
}
