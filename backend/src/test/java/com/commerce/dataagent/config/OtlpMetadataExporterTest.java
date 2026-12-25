package com.commerce.dataagent.config;

import com.commerce.dataagent.config.LangfuseEndpointPolicy.ExportState;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** 可选 OTLP 元数据导出的默认关闭、有界上报与故障隔离。 */
class OtlpMetadataExporterTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "COMMERCE_REAL_LANGFUSE", matches = "true")
    void realReceiverAcceptsMetadata() {
        ObservabilityProperties.Langfuse config = new ObservabilityProperties.Langfuse();
        config.setEnabled(true);
        config.setAllowInsecureHttp(true);
        config.setEndpoint("http://127.0.0.1:3100/api/public/otel/v1/traces");
        config.setPublicKey(System.getenv("COMMERCE_REAL_LANGFUSE_PUBLIC_KEY"));
        config.setSecretKey(System.getenv("COMMERCE_REAL_LANGFUSE_SECRET_KEY"));
        try (OtlpMetadataExporter exporter = new OtlpMetadataExporter(config, recorder)) {
            try (ObservationRecorder.SpanHandle span = recorder.start("graph.real_acceptance", "INTERNAL", Map.of())) {
                span.setAttribute("commerce.node.name", "resolveTask");
            }
            exporter.flushNow();
            assertThat(exporter.selfCheck().sent()).withFailMessage("%s", exporter.selfCheck()).isEqualTo(1);
            assertThat(exporter.selfCheck().lastErrorCode()).isNull();
        }
    }

    private static final String SECRET = "SECRET_PROBE_71cd";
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

    private ObservabilityProperties.Langfuse config(int status, long delayMillis, AtomicInteger requests,
            AtomicReference<String> body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/public/otel/v1/traces", exchange -> {
            requests.incrementAndGet();
            assertThat(exchange.getRequestHeaders().getFirst("x-langfuse-ingestion-version")).isEqualTo("4");
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            assertThat(JSON.readTree(body.get()).at("/resourceSpans/0/resource/attributes/0/value/stringValue").asText()).isEqualTo("commerce-dataagent");
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        ObservabilityProperties.Langfuse config = new ObservabilityProperties.Langfuse();
        config.setEnabled(true);
        config.setEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/api/public/otel/v1/traces");
        config.setAllowInsecureHttp(true);
        config.setPublicKey("pk-lf-test");
        config.setSecretKey("sk-lf-test");
        config.setTimeoutSeconds(2);
        config.setQueueCapacity(512);
        config.setBatchSize(128);
        config.setScheduleDelaySeconds(3);
        config.setShutdownFlushSeconds(3);
        return config;
    }

    @Test
    void disabledExporterNeverSendsAnything() {
        ObservabilityProperties.Langfuse config = new ObservabilityProperties.Langfuse();
        OtlpMetadataExporter exporter = new OtlpMetadataExporter(config, recorder);
        try (ObservationContext.ObservationScope ignored = context.start("req-off", null, null)) {
            recorder.event("graph.branch", Map.of("commerce.node.name", "resolveTask"));
        }
        assertThat(exporter.selfCheck().state()).isEqualTo(ExportState.DISABLED);
        assertThat(exporter.selfCheck().sent()).isZero();
        assertThat(exporter.selfCheck().dropped()).isZero();
    }

    @Test
    void enabledExporterSendsWhitelistedMetadataOnlyAndDoesNotRecurse() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<String> body = new AtomicReference<>();
        ObservabilityProperties.Langfuse config = config(200, 0, requests, body);
        try (OtlpMetadataExporter exporter = new OtlpMetadataExporter(config, recorder,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build())) {
            try (ObservationContext.ObservationScope ignored = context.start("req-on", null, null)) {
                try (ObservationRecorder.SpanHandle span = recorder.start("graph.resolveTask", "INTERNAL",
                        Map.of("commerce.node.name", "resolveTask", "question", SECRET))) {
                    span.setOutcome("COMPLETED");
                }
            }
            exporter.flushNow();
            assertThat(exporter.selfCheck().sent()).withFailMessage("%s", exporter.selfCheck()).isEqualTo(1);
        }
        assertThat(requests.get()).isEqualTo(1);
        assertThat(body.get()).contains("graph.resolveTask").doesNotContain(SECRET, "sk-lf-test", "pk-lf-test");
        assertThat(JSON.readTree(body.get()).at("/resourceSpans/0/scopeSpans/0/spans/0/name").asText())
                .isEqualTo("graph.resolveTask");
    }

    @Test
    void authFailureTimeoutAndFullQueueAreIsolatedFromBusiness() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<String> body = new AtomicReference<>();
        ObservabilityProperties.Langfuse config = config(401, 0, requests, body);
        config.setQueueCapacity(1);
        try (OtlpMetadataExporter exporter = new OtlpMetadataExporter(config, recorder)) {
            for (int i = 0; i < 5; i++) {
                try (ObservationContext.ObservationScope ignored = context.start("req-fail-" + i, null, null)) {
                    recorder.event("graph.branch", Map.of("commerce.node.name", "resolveTask"));
                }
            }
            assertThatCode(exporter::flushNow).doesNotThrowAnyException();
            assertThat(exporter.selfCheck().lastErrorCode()).isIn("AUTH_REJECTED", "QUEUE_FULL");
            assertThat(exporter.selfCheck().dropped()).isPositive();
        }
    }

    @Test
    void timeoutNeverBlocksCaller() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<String> body = new AtomicReference<>();
        ObservabilityProperties.Langfuse config = config(200, 4000, requests, body);
        config.setTimeoutSeconds(1);
        try (OtlpMetadataExporter exporter = new OtlpMetadataExporter(config, recorder)) {
            recorder.event("ragas.score", Map.of("commerce.outcome", "SUCCESS"));
            long started = System.nanoTime();
            exporter.flushNow();
            long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
            assertThat(elapsedMs).isLessThan(3000);
            assertThat(exporter.selfCheck().lastErrorCode()).isEqualTo("EXPORT_UNAVAILABLE");
        }
    }
}

