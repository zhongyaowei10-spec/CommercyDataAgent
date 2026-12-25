package com.commerce.dataagent.config;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.domain.rule.observability.ObservabilityProjection;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.commerce.dataagent.integration.observability.ObservabilityLogEncoder;
import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.LoggerFactory;

/**
 * 可选 Langfuse OTLP/HTTP 元数据导出器：默认关闭、有界队列/批量/超时/关闭 flush、故障隔离。
 *
 * <p>只发送 Agent/评测白名单 span 与白名单属性；不追踪自身导出请求，不重试业务，
 * 错密钥、超时、队列满或端点不可用时仅记录限频安全丢弃计数。
 */
public final class OtlpMetadataExporter implements AutoCloseable {

    private static final String[] AGENT_PREFIXES = {
            "graph.", "model.", "retrieval.", "tool.", "sql.", "ragas.", "branch."};
    private static final StructuredRuntimeLogger LOGGER = new StructuredRuntimeLogger(
            LoggerFactory.getLogger("com.commerce.dataagent.observability"),
            new ObservabilityLogEncoder());

    public record Diagnostics(LangfuseEndpointPolicy.ExportState state, long sent, long dropped,
            String lastErrorCode, int queueSize) {
    }

    private final LangfuseEndpointPolicy.ExportState state;
    private final ObservabilityProperties.Langfuse config;
    private final HttpClient client;
    private final BlockingQueue<ObservationRecorder.ObservationSpan> queue;
    private final ScheduledExecutorService scheduler;
    private final AtomicLong sent = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong lastDropLogNanos = new AtomicLong();
    private final AtomicReference<String> lastErrorCode = new AtomicReference<>();
    private volatile boolean enabled;

    public OtlpMetadataExporter(ObservabilityProperties.Langfuse config, ObservationRecorder recorder) {
        this(config, recorder, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, Math.min(5, config.getTimeoutSeconds()))))
                .followRedirects(HttpClient.Redirect.NEVER).build());
    }

    public OtlpMetadataExporter(ObservabilityProperties.Langfuse config, ObservationRecorder recorder, HttpClient client) {
        this.config = config;
        this.client = client;
        LangfuseEndpointPolicy.EndpointEvaluation evaluation = LangfuseEndpointPolicy.evaluate(config);
        this.state = evaluation.state();
        this.enabled = evaluation.exportAllowed();
        if (!enabled) {
            this.queue = null;
            this.scheduler = null;
            return;
        }
        this.queue = new ArrayBlockingQueue<>(Math.max(1, config.getQueueCapacity()));
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "commerce-observability-otlp");
            thread.setDaemon(true);
            return thread;
        });
        recorder.addListener(this::publish);
        int delay = Math.max(1, config.getScheduleDelaySeconds());
        scheduler.scheduleWithFixedDelay(this::flushBatchSafely, delay, delay, TimeUnit.SECONDS);
    }

    public void publish(ObservationRecorder.ObservationSpan span) {
        if (!enabled || span == null || !isAgentSpan(span.name())) {
            return;
        }
        if (!queue.offer(span)) {
            recordDrop("QUEUE_FULL");
        }
    }

    /** 显式自检：仅返回受控状态与计数，不输出端点或凭据，不伪报已连接。 */
    public Diagnostics selfCheck() {
        return new Diagnostics(state, sent.get(), dropped.get(), lastErrorCode.get(),
                queue == null ? 0 : queue.size());
    }

    public void flushNow() {
        if (enabled) {
            flushBatchSafely();
        }
    }

    private void flushBatchSafely() {
        try {
            List<ObservationRecorder.ObservationSpan> batch = new ArrayList<>(Math.max(1, config.getBatchSize()));
            queue.drainTo(batch, Math.max(1, config.getBatchSize()));
            if (batch.isEmpty()) {
                return;
            }
            String payload = encode(batch);
            String authorization = "Basic " + Base64.getEncoder().encodeToString(
                    (config.getPublicKey() + ":" + config.getSecretKey()).getBytes(StandardCharsets.UTF_8));
            HttpRequest request = HttpRequest.newBuilder(URI.create(config.getEndpoint().trim()))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(Duration.ofSeconds(config.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("x-langfuse-ingestion-version", "4")
                    .header("Authorization", authorization)
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                sent.addAndGet(batch.size());
            } else {
                recordDrop(response.statusCode() == 401 || response.statusCode() == 403
                        ? "AUTH_REJECTED" : "EXPORT_REJECTED");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            recordDrop("EXPORT_INTERRUPTED");
        } catch (Exception unavailable) {
            recordDrop("EXPORT_UNAVAILABLE");
        }
    }

    private String encode(List<ObservationRecorder.ObservationSpan> batch) {
        // Langfuse 4 的实际接收端会忽略缺少 resource 的批次，HTTP 200 不能证明入库。
        StringBuilder json = new StringBuilder("{\"resourceSpans\":[{\"resource\":{\"attributes\":[{\"key\":\"service.name\",\"value\":{\"stringValue\":\"commerce-dataagent\"}}]},\"scopeSpans\":[{\"scope\":{\"name\":\"commerce.observability\",\"version\":\"1.0\"},\"spans\":[");
        for (int i = 0; i < batch.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            ObservationRecorder.ObservationSpan span = batch.get(i);
            Map<String, Object> safe = ObservabilityProjection.filterExportAttributes(span.attributes());
            json.append("{\"traceId\":\"").append(span.traceId()).append("\",\"spanId\":\"").append(span.spanId()).append('"');
            if (span.parentSpanId() != null) {
                json.append(",\"parentSpanId\":\"").append(span.parentSpanId()).append('"');
            }
            java.time.Instant started = java.time.Instant.parse(span.timestamp());
            long startNanos = started.getEpochSecond() * 1_000_000_000L + started.getNano();
            long endNanos = startNanos + Math.max(0L, span.durationMs()) * 1_000_000L;
            json.append(",\"name\":\"").append(safeName(span.name())).append('"')
                    .append(",\"startTimeUnixNano\":\"").append(startNanos)
                    .append("\",\"endTimeUnixNano\":\"").append(endNanos).append('"')
                    .append(",\"attributes\":[");
            boolean first = true;
            if ("GENERATION".equals(span.kind())) {
                json.append("{\"key\":\"langfuse.observation.type\",\"value\":{\"stringValue\":\"generation\"}}");
                first = false;
            }
            for (Map.Entry<String, Object> attribute : safe.entrySet()) {
                if (!first) {
                    json.append(',');
                }
                first = false;
                json.append("{\"key\":\"").append(attribute.getKey()).append("\",\"value\":{\"stringValue\":\"")
                        .append(escape(String.valueOf(attribute.getValue()))).append("\"}}");
            }
            json.append("]}");
        }
        return json.append("]}]}]}").toString();
    }

    private static String safeName(String name) {
        return ObservationIdRules.validId(name) ? name : "commerce.metadata";
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }

    private static boolean isAgentSpan(String name) {
        if (name == null) {
            return false;
        }
        for (String prefix : AGENT_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private void recordDrop(String code) {
        String safeCode = ObservationIdRules.validId(code) ? code : "EXPORT_UNAVAILABLE";
        lastErrorCode.set(safeCode);
        dropped.incrementAndGet();
        long now = System.nanoTime();
        long previous = lastDropLogNanos.get();
        if (now - previous >= TimeUnit.SECONDS.toNanos(60) && lastDropLogNanos.compareAndSet(previous, now)) {
            LOGGER.warn("observability.export_dropped", "DEGRADED", safeCode, 0,
                    Map.of("droppedCount", dropped.get(), "sentCount", sent.get()));
        }
    }

    @Override
    public void close() {
        if (!enabled) {
            return;
        }
        enabled = false;
        flushNow();
        scheduler.shutdown();
        try {
            scheduler.awaitTermination(Math.max(1, config.getShutdownFlushSeconds()), TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            scheduler.shutdownNow();
        }
    }
}
