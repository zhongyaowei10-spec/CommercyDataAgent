package com.commerce.dataagent.integration.observability;

import com.commerce.dataagent.domain.rule.observability.ObservabilityProjection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 多位置秘密探针：默认日志、异常摘要与 OTLP 出口过滤均不得泄漏正文或凭据。 */
class ObservabilityLeakProbeTest {

    private static final String SECRET = "SECRET_PROBE_71cd";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ObservabilityLogEncoder encoder = new ObservabilityLogEncoder();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void metadataEventIsSingleLineWithCorrelationOnly() {
        ObservationContext context = new ObservationContext(Set.of());
        try (ObservationContext.ObservationScope ignored = context.start("req-1", null,
                Map.of("agentRunId", "run-1"))) {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("timestamp", "2026-12-24T16:00:00Z");
            fields.put("service", "commerce-dataagent");
            fields.put("environment", "runtime");
            fields.put("level", "INFO");
            fields.put("event", "agent.turn.completed");
            fields.put("outcome", "SUCCESS");
            fields.put("durationMs", 42);
            fields.put("agentRunId", "run-1");
            fields.putAll(encoder.currentCorrelationFields());

            String line = encoder.encode(fields);
            assertThat(line).doesNotContain("\n", "\r", SECRET);
            Map<?, ?> parsed = JSON.readValue(line, Map.class);
            assertThat(parsed.get("event")).isEqualTo("agent.turn.completed");
            assertThat(parsed.get("requestId")).isEqualTo("req-1");
            assertThat(parsed.get("agentRunId")).isEqualTo("run-1");
            assertThat(parsed.get("traceId")).isNotNull();
            assertThat(parsed.get("spanId")).isNotNull();
        }
    }

    @Test
    void probesInQuestionsKnowledgeSqlModelHeadersAndExceptionsAreRejected() {
        String[] forbiddenFields = {
                "question", "answer", "prompt", "knowledgeText", "sql", "sqlParameters",
                "modelResponse", "headers", "authorization", "exceptionMessage", "cause",
                "previousCandidate", "claims", "toolArguments", "reasoning", "retrievedContexts"
        };
        for (String field : forbiddenFields) {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("event", "agent.turn.completed");
            fields.put(field, "value with " + SECRET);
            String line = encoder.encode(fields);
            assertThat(line).as(field).doesNotContain(SECRET, "\n", "\r");
            assertThat(JSON.readValue(line, Map.class).get("event")).isEqualTo("observability.redaction_failed");
        }
    }

    @Test
    void exceptionSummaryKeepsApplicationFramesWithoutMessageOrCause() {
        RuntimeException cause = new IllegalStateException("db credential " + SECRET);
        RuntimeException outer = new RuntimeException("question " + SECRET, cause);
        Map<String, Object> summary = ObservabilityProjection.safeExceptionSummary(
                outer, "com.commerce.dataagent");

        assertThat(JSON.writeValueAsString(summary)).doesNotContain(SECRET, "question", "credential");
        assertThat(summary).containsEntry("errorType", "RuntimeException");
        assertThat(summary.get("stackFrames")).asList().isNotEmpty();
    }

    @Test
    void exportFilterRemovesAutomaticFrameworkEvents() {
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("commerce.event", "ragas.score");
        attributes.put("commerce.sample.id", "sample-1");
        attributes.put("gen_ai.usage.input_tokens", 120);
        attributes.put("http.url", "https://judge.internal/v1?key=" + SECRET);
        attributes.put("http.request.header.authorization", "Bearer " + SECRET);
        attributes.put("db.statement", "SELECT " + SECRET);
        attributes.put("db.query.text", "SELECT " + SECRET);
        attributes.put("gen_ai.prompt.0.content", SECRET);
        attributes.put("gen_ai.completion.0.content", SECRET);
        attributes.put("custom.secret", SECRET);

        Map<String, Object> filtered = ObservabilityProjection.filterExportAttributes(attributes);
        assertThat(filtered).containsOnlyKeys(
                "commerce.event", "commerce.sample.id", "gen_ai.usage.input_tokens");
        assertThat(JSON.writeValueAsString(filtered)).doesNotContain(SECRET);
    }

    @Test
    void controlCharactersAndOversizedPayloadsDegradeWithoutBypass() {
        assertThat(encoder.encode(Map.of("event", "line\ninject " + SECRET)))
                .doesNotContain(SECRET, "\n", "\r");
        assertThat(encoder.encode(Map.of("message", "x".repeat(600) + SECRET)))
                .contains("observability.redaction_failed").doesNotContain(SECRET);
        assertThat(encoder.encode(Map.of("event", "x".repeat(17000) + SECRET)))
                .contains("observability.redaction_failed").doesNotContain(SECRET);

        assertThatThrownBy(() -> ObservabilityProjection.projectLogEvent(Map.of("question", SECRET)))
                .isInstanceOf(ObservabilityProjection.RedactionFailure.class)
                .hasMessage("FIELD_NOT_ALLOWED");
    }
}
