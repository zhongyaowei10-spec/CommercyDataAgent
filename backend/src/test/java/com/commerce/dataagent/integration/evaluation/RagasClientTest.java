package com.commerce.dataagent.integration.evaluation;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;

class RagasClientTest {
    private static final String WORKER_TOKEN = "worker-secret-token";
    private final JsonMapper json = JsonMapper.builder().build();
    private HttpServer server;

    @AfterEach void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private EvaluationScoringProperties properties(int timeoutSeconds) {
        EvaluationScoringProperties properties = new EvaluationScoringProperties();
        properties.setWorkerUrl(server == null ? "http://127.0.0.1:1" : "http://127.0.0.1:" + server.getAddress().getPort());
        properties.setWorkerToken(WORKER_TOKEN);
        properties.setWorkerTimeoutSeconds(timeoutSeconds);
        properties.setJudgeModel("deepseek-chat");
        return properties;
    }

    private ScoreRequest request() {
        return new ScoreRequest(1, "run-1", "sample-1", "attempt-1", "faithfulness", "1",
                "退款按哪天统计？", "按退款成功日统计。", List.of("退款金额以退款成功事件发生时间归属。"), "judge-local-v1");
    }

    private ObjectNode response(EvaluationScoringProperties properties) {
        ObjectNode payload = (ObjectNode) json.readTree("""
                {"protocolVersion":1,"runId":"run-1","sampleId":"sample-1","attemptId":"attempt-1",
                 "metricId":"faithfulness","metricVersion":"1","engineVersion":"ragas-0.4.4",
                 "judgeConfigHash":"%s","status":"SUCCESS","score":0.75,"reason":"SCORED",
                 "claims":[{"statement":"甲","supported":true},{"statement":"乙","supported":true},
                   {"statement":"丙","supported":true},{"statement":"丁","supported":false}]}
                """.formatted(properties.judgeConfigHash()));
        return payload;
    }

    private void serve(int status, String body) throws Exception {
        serve(status, body, null, null, 0);
    }

    private void serve(int status, String body, AtomicReference<String> receivedBody, AtomicReference<String> auth)
            throws Exception {
        serve(status, body, receivedBody, auth, 0);
    }

    private void serve(int status, String body, AtomicReference<String> receivedBody, AtomicReference<String> auth,
            long delayMillis) throws Exception {
        if (server != null) {
            server.stop(0);
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/score", exchange -> {
            if (auth != null) {
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            }
            if (receivedBody != null) {
                receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            write(exchange, status, body);
        });
        server.start();
    }

    private void write(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private void attach(EvaluationScoringProperties properties) {
        properties.setWorkerUrl("http://127.0.0.1:" + server.getAddress().getPort());
    }

    private RagasClientException failure(EvaluationScoringProperties properties, ScoreRequest request,
            String expectedHash, String expectedEngine) {
        RagasClient client = new RagasClient(properties);
        return assertThrows(RagasClientException.class, () -> client.score(request, expectedHash, expectedEngine));
    }

    @Test void frozenJudgeConfigHashMatchesWorkerCanonicalization() {
        EvaluationScoringProperties properties = properties(30);
        assertEquals("4345c76c994dc86300e9c7df132abd4b9db08a412b891d0e14cfc20a57694d21",
                properties.judgeConfigHash());
        assertTrue(properties.judgeValid());
    }

    @Test void postsAuthenticatedBoundedRequestAndValidatesFrozenConfig() throws Exception {
        EvaluationScoringProperties properties = properties(2);
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        serve(200, response(properties).toString(), body, auth);
        attach(properties);
        RagasClient client = new RagasClient(properties);
        ScoreResponse response = client.score(request(), properties.judgeConfigHash(), "ragas-0.4.4");
        assertEquals("SUCCESS", response.status());
        assertEquals(0, new java.math.BigDecimal("0.75").compareTo(response.score()));
        assertEquals(4, response.claims().size());
        assertEquals("Bearer " + WORKER_TOKEN, auth.get());
        assertFalse(body.get().contains(WORKER_TOKEN));
        assertEquals("run-1", json.readTree(body.get()).get("runId").asText());
        assertFalse(body.get().contains("apiKey"));
    }

    @Test void workerErrorStatusIsReturnedWithoutFakeScore() throws Exception {
        EvaluationScoringProperties properties = properties(2);
        ObjectNode error = response(properties);
        error.put("status", "ERROR").putNull("score").put("reason", "JUDGE_TIMEOUT");
        error.set("claims", json.createArrayNode());
        serve(200, error.toString());
        attach(properties);
        RagasClient client = new RagasClient(properties);
        ScoreResponse response = client.score(request(), properties.judgeConfigHash(), "ragas-0.4.4");
        assertEquals("ERROR", response.status());
        assertEquals("JUDGE_TIMEOUT", response.reason());
        assertNull(response.score());
        assertTrue(response.claims().isEmpty());
    }

    @Test void mapsHttpAuthProtocolTimeoutAndFormatFailures() throws Exception {
        EvaluationScoringProperties properties = properties(2);
        serve(401, "{\"error\":\"unauthorized\"}");
        attach(properties);
        assertEquals("JUDGE_UNAVAILABLE",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());
        serve(400, "{\"error\":\"invalid request\"}");
        attach(properties);
        assertEquals("UNSUPPORTED_PROTOCOL",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());
        serve(504, "");
        attach(properties);
        assertEquals("JUDGE_TIMEOUT",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());
        serve(200, "not-json");
        attach(properties);
        assertEquals("INVALID_OUTPUT",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());

        ObjectNode wrongIdentity = response(properties);
        wrongIdentity.put("attemptId", "other-attempt");
        serve(200, wrongIdentity.toString());
        attach(properties);
        assertEquals("INVALID_OUTPUT",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());

        ObjectNode wrongScore = response(properties);
        wrongScore.put("score", 0.5);
        serve(200, wrongScore.toString());
        attach(properties);
        assertEquals("INVALID_OUTPUT",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());
    }

    @Test void rejectsChangedJudgeConfigOrEngineVersion() throws Exception {
        EvaluationScoringProperties properties = properties(2);
        serve(200, response(properties).toString());
        attach(properties);
        assertEquals("JUDGE_UNAVAILABLE",
                failure(properties, request(), "c".repeat(64), "ragas-0.4.4").getReason());
        assertEquals("JUDGE_UNAVAILABLE",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.5").getReason());
    }

    @Test void enforcesFiniteTimeoutAndBoundedResponse() throws Exception {
        serve(200, "{}", null, null, 1600);
        EvaluationScoringProperties timeout = properties(1);
        attach(timeout);
        assertEquals("JUDGE_TIMEOUT",
                failure(timeout, request(), timeout.judgeConfigHash(), "ragas-0.4.4").getReason());

        EvaluationScoringProperties properties = properties(2);
        serve(200, " ".repeat(262145));
        attach(properties);
        assertEquals("INVALID_OUTPUT",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());
    }

    @Test void unconfiguredOrUnreachableWorkerFailsAsJudgeUnavailable() throws Exception {
        EvaluationScoringProperties properties = properties(2);
        properties.setWorkerUrl("");
        assertEquals("JUDGE_UNAVAILABLE",
                failure(properties, request(), properties.judgeConfigHash(), "ragas-0.4.4").getReason());

        EvaluationScoringProperties noToken = properties(2);
        noToken.setWorkerToken("");
        assertEquals("JUDGE_UNAVAILABLE",
                failure(noToken, request(), noToken.judgeConfigHash(), "ragas-0.4.4").getReason());

        serve(200, "{}");
        EvaluationScoringProperties unreachable = properties(2);
        attach(unreachable);
        server.stop(0);
        server = null;
        assertEquals("JUDGE_UNAVAILABLE",
                failure(unreachable, request(), unreachable.judgeConfigHash(), "ragas-0.4.4").getReason());
    }
}
