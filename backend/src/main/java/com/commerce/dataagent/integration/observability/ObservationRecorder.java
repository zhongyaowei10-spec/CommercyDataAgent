package com.commerce.dataagent.integration.observability;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.domain.rule.observability.ObservabilityFields;
import com.commerce.dataagent.domain.rule.observability.ObservabilityProjection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 进程内受控 span 记录器：仅采集白名单元数据，显式 scope 嵌套形成父子层次。
 *
 * <p>为 Graph 节点、模型调用、检索、Tool 与评分提供统一观测记录；不依赖 OTel SDK，
 * 后续可选 OTLP 导出从 {@link #spans()} 读取并再次经出口过滤，不阻塞业务执行。
 */
public final class ObservationRecorder {

    private static final int MAX_SPANS = 2048;

    public record ObservationSpan(String name, String kind, String traceId, String parentSpanId,
            String spanId, String timestamp, long durationMs, String outcome, String errorCode,
            String status, Map<String, Object> attributes) {
    }

    private final ObservationContext context;
    private final List<ObservationSpan> spans = new CopyOnWriteArrayList<>();
    private final Map<String, AtomicInteger> invocationIndexes = new ConcurrentHashMap<>();
    private final List<Consumer<ObservationSpan>> listeners = new CopyOnWriteArrayList<>();

    public ObservationRecorder(ObservationContext context) {
        this.context = context;
    }

    /** 注册可选导出监听器；监听器异常不得影响业务执行。 */
    public void addListener(Consumer<ObservationSpan> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public List<ObservationSpan> spans() {
        return List.copyOf(spans);
    }

    public void clear() {
        spans.clear();
        invocationIndexes.clear();
    }

    /** 按本轮节点名生成单调递增的实际调用序号，重复节点互不覆盖。 */
    public int nextInvocationIndex(String nodeName) {
        return invocationIndexes.computeIfAbsent(nodeName, ignored -> new AtomicInteger()).incrementAndGet();
    }

    /** 开启一个具名子 span，并在结束时恢复原 MDC 与关联上下文。 */
    public SpanHandle start(String name, String kind, Map<String, Object> attributes) {
        TraceContextCarrier parent = context.current();
        String traceId = parent == null ? ObservationIdRules.newTraceId() : parent.getTraceId();
        String requestId = parent == null ? ObservationIdRules.newRequestId() : parent.getRequestId();
        String flags = parent == null ? "00" : parent.getTraceFlags();
        String spanId = ObservationIdRules.newSpanId();
        TraceContextCarrier.TraceContextCarrierBuilder builder = TraceContextCarrier.builder()
                .requestId(requestId).traceId(traceId).spanId(spanId).traceFlags(flags);
        if (parent != null) {
            builder.conversationId(parent.getConversationId())
                    .agentRunId(parent.getAgentRunId())
                    .evaluationRunId(parent.getEvaluationRunId())
                    .turnId(parent.getTurnId())
                    .sampleId(parent.getSampleId())
                    .attemptId(parent.getAttemptId())
                    .retryOf(parent.getRetryOf())
                    .sourceAttemptId(parent.getSourceAttemptId());
        }
        SpanHandle handle = new SpanHandle(name, kind, traceId, parent == null ? null : parent.getSpanId(),
                spanId, context.activate(builder.build()));
        if (attributes != null) {
            for (Map.Entry<String, Object> entry : attributes.entrySet()) {
                handle.setAttribute(entry.getKey(), entry.getValue());
            }
        }
        return handle;
    }

    /** 记录不打开独立作用域的瞬时安全事件（如条件边决定之后）。 */
    public void event(String name, Map<String, Object> attributes) {
        TraceContextCarrier current = context.current();
        String traceId = current == null ? ObservationIdRules.newTraceId() : current.getTraceId();
        String spanId = current == null ? ObservationIdRules.newSpanId() : current.getSpanId();
        Map<String, Object> safe = ObservabilityProjection.filterExportAttributes(attributes == null ? Map.of() : attributes);
        safe.put("commerce.event", name);
        append(new ObservationSpan(name, "EVENT", traceId, null, spanId, Instant.now().toString(),
                0L, "RECORDED", null, "OK", safe));
    }

    private void append(ObservationSpan span) {
        spans.add(span);
        while (spans.size() > MAX_SPANS) {
            spans.remove(0);
        }
        for (Consumer<ObservationSpan> listener : listeners) {
            try {
                listener.accept(span);
            } catch (RuntimeException ignored) {
                // 可选导出故障不得阻断 Agent、问答或评测业务。
            }
        }
    }

    public final class SpanHandle implements AutoCloseable {
        private final String name;
        private final String kind;
        private final String traceId;
        private final String parentSpanId;
        private final String spanId;
        private final Instant timestamp;
        private final long startedNanos;
        private final ObservationContext.ObservationScope scope;
        private final Map<String, Object> attributes = new LinkedHashMap<>();
        private String outcome = "UNKNOWN";
        private String errorCode;
        private String status = "OK";
        private boolean ended;

        private SpanHandle(String name, String kind, String traceId, String parentSpanId, String spanId,
                ObservationContext.ObservationScope scope) {
            this.name = name;
            this.kind = kind;
            this.traceId = traceId;
            this.parentSpanId = parentSpanId;
            this.spanId = spanId;
            this.timestamp = Instant.now();
            this.startedNanos = System.nanoTime();
            this.scope = scope;
        }

        public void setAttribute(String key, Object value) {
            if (key != null && value != null) {
                attributes.putAll(ObservabilityProjection.filterExportAttributes(Map.of(key, value)));
            }
        }

        public void setAttributes(Map<String, ?> values) {
            if (values != null) {
                attributes.putAll(ObservabilityProjection.filterExportAttributes(values));
            }
        }

        public void setOutcome(String value) {
            if (ObservationIdRules.validId(value)) {
                outcome = value;
            }
        }

        public void setErrorCode(String value) {
            if (ObservationIdRules.validId(value)) {
                errorCode = value;
            }
        }

        public void markError(String code) {
            status = "ERROR";
            outcome = "FAILED";
            setErrorCode(code);
        }

        @Override
        public void close() {
            if (ended) {
                return;
            }
            ended = true;
            try {
                scope.close();
            } finally {
                long durationMs = (System.nanoTime() - startedNanos) / 1_000_000L;
                Map<String, Object> safe = new LinkedHashMap<>(attributes);
                safe.put("commerce.event", name);
                safe.put("commerce.outcome", outcome);
                if (errorCode != null) {
                    safe.put("commerce.error.code", errorCode);
                }
                append(new ObservationSpan(name, kind, traceId, parentSpanId, spanId, timestamp.toString(),
                        durationMs, outcome, errorCode, status, safe));
            }
        }
    }

    /** 供业务 ID 从运行状态同步到当前作用域的受控字段集合。 */
    public static Map<String, String> businessIds(String conversationId, String agentRunId,
            String evaluationRunId, String sampleId, String attemptId) {
        Map<String, String> ids = new LinkedHashMap<>();
        putIfValid(ids, "conversationId", conversationId);
        putIfValid(ids, "agentRunId", agentRunId);
        putIfValid(ids, "evaluationRunId", evaluationRunId);
        putIfValid(ids, "sampleId", sampleId);
        putIfValid(ids, "attemptId", attemptId);
        return ids;
    }

    private static void putIfValid(Map<String, String> target, String key, String value) {
        if (ObservabilityFields.BUSINESS_ID_FIELDS.contains(key) && ObservationIdRules.validId(value)) {
            target.put(key, value);
        }
    }
}
