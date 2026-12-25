package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationReferenceResult;
import java.math.BigDecimal;
import java.sql.SQLTimeoutException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.exceptions.PersistenceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class EvaluationReferenceServiceTest {
    private static final String HASH = "b".repeat(64);
    private final JsonMapper json = JsonMapper.builder().build();
    private EvaluationBaselineRegistryService registry;
    private EvaluationRuntimeService runtime;
    private EvaluationReferenceService service;

    @BeforeEach void setUp() {
        registry = mock(EvaluationBaselineRegistryService.class);
        runtime = mock(EvaluationRuntimeService.class);
        service = new EvaluationReferenceService(registry);
        when(registry.runtime("golden-core")).thenReturn(runtime);
    }

    private EvaluationRunContext context() {
        EvaluationRunContext context = new EvaluationRunContext();
        context.setDatasetVersionId(1L);
        context.setDatasetHash("a".repeat(64));
        context.setBaselineId("golden-core");
        context.setBaselineHash(HASH);
        context.setDataHash("c".repeat(64));
        context.setRuleVersion("V1");
        context.setSchemaVersion("S1");
        context.setKnowledgeIndexVersion("V1");
        context.setEmbeddingId("embedding-test");
        context.setEmbeddingDimensions(64);
        context.setModelId("model-test");
        context.setPromptVersion("CHAT-SQL-PROMPT-2");
        context.setKnowledgeSpaceId("eval_knowledge");
        context.setSchemaSpaceId("eval_schema");
        context.setAsOf(Instant.parse("2026-12-12T04:00:00Z"));
        context.setTimeZone("Asia/Shanghai");
        context.setTopK(5);
        context.setMode("FULL_AGENT");
        com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.identity(context);
        return context;
    }

    private JsonNode definition(String sql, String parametersJson, String rowsJson) {
        return json.readTree("""
                {"mode":"FULL_AGENT","knowledgeVersion":"V1","schemaVersion":"S1",
                 "baseline":{"id":"golden-core","hash":"%s","asOf":"2026-12-12T04:00:00Z","timeZone":"Asia/Shanghai"},
                 "reference":{"sql":%s,"parameters":%s,
                   "columns":[{"name":"value","type":"DECIMAL","unit":"CNY"}],
                   "rows":%s,"ordered":false,"scale":2,"roundingMode":"HALF_UP"}}
                """.formatted(HASH, json.writeValueAsString(sql), parametersJson, rowsJson));
    }

    private JsonNode standard() {
        return definition("SELECT SUM(amount) AS value FROM order_events WHERE event_type = ?",
                "[{\"type\":\"STRING\",\"value\":\"PAYMENT\"}]", "[[\"318.00\"]]");
    }

    private List<Map<String, Object>> rows(Object value) {
        Map<String, Object> row = new HashMap<>();
        row.put("value", value);
        return List.of(row);
    }

    @Test void executesValidatedReferenceThroughConfiguredBaselineOnly() {
        when(runtime.referenceQuery(anyString(), anyList())).thenAnswer(invocation -> rows(new BigDecimal("318.00")));
        EvaluationReferenceResult result = service.execute(context(), standard());
        assertEquals(EvaluationReferenceResult.SUCCESS, result.getStatus());
        assertFalse(result.getBaselineError());
        assertNull(result.getFailureSource());
        assertEquals(1, result.getRows().size());
        assertEquals(0, new BigDecimal("318.00").compareTo((BigDecimal) result.getRows().getFirst().getFirst()));
        assertEquals("value", result.getColumns().getFirst().getName());
        verify(registry, times(2)).verify(any());
        verify(runtime).referenceQuery(eq("SELECT SUM(amount) AS value FROM order_events WHERE event_type = ?"),
                eq(List.of("PAYMENT")));
    }

    @Test void rejectsWritesMultipleStatementsUnauthorizedTablesAndUnboundParameters() {
        List<JsonNode> rejected = List.of(
                definition("DELETE FROM orders", "[]", "[]"),
                definition("UPDATE orders SET total_amount = 0", "[]", "[]"),
                definition("SELECT id FROM orders; DELETE FROM orders", "[]", "[]"),
                definition("SELECT password_hash FROM accounts", "[]", "[]"),
                definition("SELECT id FROM orders WHERE id = ?", "[]", "[]"),
                definition("SELECT id FROM orders WHERE id = ?", "[{\"type\":\"LONG\",\"value\":\"1\"},{\"type\":\"LONG\",\"value\":\"2\"}]", "[]"));
        for (JsonNode sample : rejected) {
            EvaluationReferenceResult result = service.execute(context(), sample);
            assertEquals(EvaluationReferenceResult.ERROR, result.getStatus());
            assertTrue(result.getBaselineError());
            assertEquals(EvaluationReferenceResult.BASELINE_SOURCE, result.getFailureSource());
            assertEquals("REFERENCE_REJECTED", result.getErrorCode());
        }
        verify(runtime, never()).referenceQuery(anyString(), anyList());
    }

    @Test void timeoutIsInterceptedAsBaselineErrorWithoutLeakingDetails() {
        when(runtime.referenceQuery(anyString(), anyList())).thenThrow(
                new PersistenceException("jdbc secret password", new SQLTimeoutException("statement timeout")));
        EvaluationReferenceResult result = service.execute(context(), standard());
        assertEquals(EvaluationReferenceResult.ERROR, result.getStatus());
        assertTrue(result.getBaselineError());
        assertEquals("REFERENCE_TIMEOUT", result.getErrorCode());
        assertFalse(json.writeValueAsString(result).contains("secret"));
    }

    @Test void rowLimitColumnsAndSnapshotMismatchAreBaselineErrors() {
        List<Map<String, Object>> tooMany = new ArrayList<>();
        for (int index = 0; index <= 5000; index++) {
            tooMany.add(Map.of("value", BigDecimal.ONE));
        }
        when(runtime.referenceQuery(anyString(), anyList())).thenReturn(tooMany);
        assertEquals("REFERENCE_ROW_LIMIT", service.execute(context(), standard()).getErrorCode());

        reset(runtime);
        when(registry.runtime("golden-core")).thenReturn(runtime);
        when(runtime.referenceQuery(anyString(), anyList())).thenReturn(List.of(Map.of("other", BigDecimal.ONE)));
        assertEquals("REFERENCE_COLUMNS_MISMATCH", service.execute(context(), standard()).getErrorCode());

        reset(runtime);
        when(registry.runtime("golden-core")).thenReturn(runtime);
        when(runtime.referenceQuery(anyString(), anyList())).thenReturn(rows(new BigDecimal("319.00")));
        EvaluationReferenceResult mismatch = service.execute(context(), standard());
        assertEquals("REFERENCE_SNAPSHOT_MISMATCH", mismatch.getErrorCode());
        assertTrue(mismatch.getBaselineError());
    }

    @Test void baselineMismatchOrVerificationFailureStopsBeforeQuery() {
        JsonNode definition = json.readTree(standard().toString().replace(HASH, "d".repeat(64)));
        EvaluationReferenceResult mismatch = service.execute(context(), definition);
        assertEquals("BASELINE_MISMATCH", mismatch.getErrorCode());
        verify(runtime, never()).referenceQuery(anyString(), anyList());
        verify(registry, never()).verify(any());

        doThrow(new IllegalStateException("baseline changed")).when(registry).verify(any());
        EvaluationReferenceResult changed = service.execute(context(), standard());
        assertEquals("BASELINE_MISMATCH", changed.getErrorCode());
        verify(runtime, never()).referenceQuery(anyString(), anyList());
    }

    @Test void verificationFailureAfterQueryMarksBaselineError() {
        when(runtime.referenceQuery(anyString(), anyList())).thenAnswer(invocation -> rows(new BigDecimal("318.00")));
        doNothing().doThrow(new IllegalStateException("changed during query")).when(registry).verify(any());
        EvaluationReferenceResult result = service.execute(context(), standard());
        assertEquals("BASELINE_MISMATCH", result.getErrorCode());
        assertTrue(result.getBaselineError());
    }

    @Test void unconfiguredBaselineAndInvalidDefinitionReturnBaselineErrors() {
        when(registry.runtime("golden-core")).thenThrow(new IllegalArgumentException("baseline not configured"));
        EvaluationReferenceResult unavailable = service.execute(context(), standard());
        assertEquals("BASELINE_UNAVAILABLE", unavailable.getErrorCode());
        assertTrue(unavailable.getBaselineError());

        EvaluationReferenceResult invalid = service.execute(context(),
                json.readTree("{\"mode\":\"FULL_AGENT\",\"knowledgeVersion\":\"V1\",\"schemaVersion\":\"S1\","
                        + "\"baseline\":{\"id\":\"golden-core\",\"hash\":\"" + HASH
                        + "\",\"asOf\":\"2026-12-12T04:00:00Z\",\"timeZone\":\"Asia/Shanghai\"}}"));
        assertEquals("REFERENCE_INVALID", invalid.getErrorCode());
        assertTrue(invalid.getBaselineError());
    }

    @Test void definitionHasNoJdbcOrDockerConnectionInput() {
        // 参考服务只接受已注册基线标识；定义中任何 URL 字段都不会被读取为连接配置。
        JsonNode definition = json.readTree(standard().toString().replace("\"reference\":",
                "\"jdbcUrl\":\"jdbc:mysql://evil.example/db\",\"dockerCommand\":\"docker exec mysql\",\"reference\":"));
        when(runtime.referenceQuery(anyString(), anyList())).thenAnswer(invocation -> rows(new BigDecimal("318.00")));
        EvaluationReferenceResult result = service.execute(context(), definition);
        assertEquals(EvaluationReferenceResult.SUCCESS, result.getStatus());
        verify(registry).runtime("golden-core");
        verify(runtime).referenceQuery(anyString(), anyList());
    }
}
