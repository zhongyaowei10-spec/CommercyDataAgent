package com.commerce.dataagent.integration.evaluation;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Java CLIENT 到 Worker SERVER 的 W3C traceparent 关联，评分协议与 ERROR 状态不变。 */
class RagasClientPropagationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ObservationContext context = new ObservationContext(Set.of());
    private final ObservationRecorder recorder = new ObservationRecorder(context);
    private HttpServer server;

    @AfterEach
    void stop() {
        MDC.clear();
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void injectsTraceparentOnlyAndRecordsHttp200ErrorStatus() throws Exception {
        AtomicReference<String> traceparent = new AtomicReference<>();
        AtomicReference<String> baggage = new AtomicReference<>();
        AtomicReference<String> receivedBody = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/score", exchange -> {
            traceparent.set(exchange.getRequestHeaders().getFirst(ObservationContext.TRACEPARENT_HEADER));
            baggage.set(exchange.getRequestHeaders().getFirst("baggage"));
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            EvaluationScoringProperties props = new EvaluationScoringProperties();
            String body = """
                    {"protocolVersion":1,"runId":"run-1","sampleId":"sample-1","attemptId":"attempt-1",
                     "metricId":"faithfulness","metricVersion":"1","engineVersion":"ragas-0.4.4",
                     "judgeConfigHash":"%s","status":"ERROR","score":null,"reason":"JUDGE_UNAVAILABLE","claims":[]}
                    """.formatted(props.judgeConfigHash());
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        EvaluationScoringProperties properties = new EvaluationScoringProperties();
        properties.setWorkerUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.setWorkerToken("worker-secret-token");
        RagasClient client = new RagasClient(properties,
                java.net.http.HttpClient.newHttpClient(), context, recorder);
        ScoreRequest request = new ScoreRequest(1, "run-1", "sample-1", "attempt-1", "faithfulness", "1",
                "退款按哪天统计？", "按退款成功日统计。", List.of("退款金额以退款成功事件发生时间归属。"), "judge-local-v1");

        try (ObservationContext.ObservationScope ignored = context.start("req-score", null,
                java.util.Map.of("evaluationRunId", "run-1", "sampleId", "sample-1", "attemptId", "attempt-1"))) {
            ScoreResponse response = client.score(request, properties.judgeConfigHash(), "ragas-0.4.4");
            assertThat(response.status()).isEqualTo("ERROR");
        }

        ObservationIdRules.Traceparent parsed = ObservationIdRules.parseTraceparent(traceparent.get());
        assertThat(parsed).isNotNull();
        assertThat(baggage.get()).isNull();
        assertThat(JSON.readTree(receivedBody.get()).size()).isEqualTo(10);
        assertThat(receivedBody.get()).doesNotContain("traceparent", "baggage", "worker-secret-token");
        assertThat(recorder.spans()).hasSize(1);
        ObservationRecorder.ObservationSpan span = recorder.spans().get(0);
        assertThat(span.name()).isEqualTo("ragas.score.client");
        assertThat(span.kind()).isEqualTo("CLIENT");
        assertThat(span.traceId()).isEqualTo(parsed.traceId());
        assertThat(span.spanId()).isEqualTo(parsed.parentSpanId());
        assertThat(span.attributes()).containsEntry("commerce.score.status", "ERROR")
                .containsEntry("commerce.reason.code", "JUDGE_UNAVAILABLE");
        assertThat(context.current()).isNull();
    }
}
