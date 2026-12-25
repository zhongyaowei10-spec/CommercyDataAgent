package com.commerce.dataagent.integration.observability;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import org.slf4j.MDC;

/**
 * 请求与后台任务的关联载体生命周期管理。
 *
 * <p>通过 OTel Context 与 SLF4J MDC 同步维护可序列化载体；每次进入显式创建子 spanId，
 * 退出时在 finally 中关闭 scope 并恢复原 MDC，避免异步交错或异常导致的串号与残留。
 * 不依赖 Langfuse 是否开启，也不使用业务固定 Clock 作为遥测时间来源。
 */
public final class ObservationContext {

    public static final String MDC_REQUEST_ID = "requestId";
    public static final String MDC_TRACE_ID = "traceId";
    public static final String MDC_SPAN_ID = "spanId";
    public static final String TRUSTED_SOURCE_HEADER = "X-Commerce-Trusted-Source";
    public static final String TRACEPARENT_HEADER = "traceparent";

    private static final ContextKey<TraceContextCarrier> CARRIER_KEY = ContextKey.named("commerce.observability.carrier");
    private static final W3CTraceContextPropagator PROPAGATOR = W3CTraceContextPropagator.getInstance();
    private static final Set<String> BUSINESS_ID_FIELDS = Set.of(
            "conversationId", "agentRunId", "evaluationRunId", "turnId", "sampleId", "attemptId",
            "retryOf", "sourceAttemptId");

    private static final ObservationContext DEFAULT = new ObservationContext(Set.of());

    private final Set<String> trustedSources;

    public ObservationContext(Set<String> trustedSources) {
        this.trustedSources = trustedSources == null ? Set.of() : Set.copyOf(trustedSources);
    }

    /** 为后台任务或评分尝试打开独立 root 关联；不依赖 HTTP 请求上下文。 */
    public static ObservationScope openRoot(Map<String, String> businessIds) {
        return DEFAULT.start(ObservationIdRules.newRequestId(), null, businessIds);
    }

    /** 打开一次执行关联；parent 为可信提取的 traceparent，否则创建新的 root trace。 */
    public ObservationScope start(String requestId, ObservationIdRules.Traceparent parent,
            Map<String, String> businessIds) {
        String checkedRequestId = ObservationIdRules.validId(requestId) ? requestId : ObservationIdRules.newRequestId();
        String traceId = parent == null ? ObservationIdRules.newTraceId() : parent.traceId();
        String traceFlags = parent == null ? "00" : parent.traceFlags();
        String spanId = ObservationIdRules.newSpanId();
        TraceContextCarrier carrier = TraceContextCarrier.builder()
                .requestId(checkedRequestId).traceId(traceId).spanId(spanId).traceFlags(traceFlags)
                .build();
        if (businessIds != null && !businessIds.isEmpty()) {
            carrier = withSafeBusinessIds(carrier, businessIds);
        }
        return activate(carrier);
    }

    /** 在已有载体下打开子作用域（例如 Graph 节点、后台尝试、跨线程执行器）。 */
    public ObservationScope activate(TraceContextCarrier carrier) {
        Map<String, String> previousMdc = MDC.getCopyOfContextMap();
        Context previous = Context.current();
        SpanContext spanContext = SpanContext.create(carrier.getTraceId(), carrier.getSpanId(),
                traceFlags(carrier), TraceState.getDefault());
        Context next = previous.with(CARRIER_KEY, carrier).with(Span.wrap(spanContext));
        Scope otelScope = next.makeCurrent();
        applyMdc(carrier);
        return new ObservationScope(otelScope, previousMdc);
    }

    /** 仅读取当前合法 W3C traceId 用于数据库可空关联；缺失返回 null，不生成伪造值。 */
    public static String currentTraceId() {
        TraceContextCarrier carrier = Context.current().get(CARRIER_KEY);
        if (carrier != null && ObservationIdRules.validTraceId(carrier.getTraceId())) {
            return carrier.getTraceId();
        }
        String traceId = MDC.get(MDC_TRACE_ID);
        return ObservationIdRules.validTraceId(traceId) ? traceId : null;
    }

    /** 读取当前关联；不存在时返回 null，绝不生成伪造业务 ID。 */
    public TraceContextCarrier current() {
        TraceContextCarrier carrier = Context.current().get(CARRIER_KEY);
        if (carrier != null) {
            return carrier;
        }
        String requestId = MDC.get(MDC_REQUEST_ID);
        String traceId = MDC.get(MDC_TRACE_ID);
        String spanId = MDC.get(MDC_SPAN_ID);
        if (!ObservationIdRules.validId(requestId) || !ObservationIdRules.validTraceId(traceId)
                || !ObservationIdRules.validSpanId(spanId)) {
            return null;
        }
        TraceContextCarrier.TraceContextCarrierBuilder builder = TraceContextCarrier.builder()
                .requestId(requestId).traceId(traceId).spanId(spanId);
        for (String field : BUSINESS_ID_FIELDS) {
            String value = MDC.get(field);
            if (ObservationIdRules.validId(value)) {
                switch (field) {
                    case "conversationId" -> builder.conversationId(value);
                    case "agentRunId" -> builder.agentRunId(value);
                    case "evaluationRunId" -> builder.evaluationRunId(value);
                    case "turnId" -> builder.turnId(value);
                    case "sampleId" -> builder.sampleId(value);
                    case "attemptId" -> builder.attemptId(value);
                    case "retryOf" -> builder.retryOf(value);
                    case "sourceAttemptId" -> builder.sourceAttemptId(value);
                    default -> {
                    }
                }
            }
        }
        return builder.build();
    }

    /** 在当前作用域追加合法业务 ID，返回新的子作用域，退出后恢复原 MDC 与 Context。 */
    public ObservationScope withBusinessIds(Map<String, String> businessIds) {
        TraceContextCarrier current = current();
        if (current == null) {
            throw new IllegalStateException("OBSERVATION_CONTEXT_MISSING");
        }
        return activate(withSafeBusinessIds(current, businessIds));
    }

    /** 向出站请求头写入 W3C traceparent；只在当前存在合法关联时写入。 */
    public void injectTraceparent(Map<String, String> headers) {
        TraceContextCarrier carrier = current();
        if (carrier == null || headers == null) {
            return;
        }
        SpanContext spanContext = SpanContext.create(carrier.getTraceId(), carrier.getSpanId(),
                traceFlags(carrier), TraceState.getDefault());
        Map<String, String> carrierMap = new HashMap<>();
        PROPAGATOR.inject(Context.root().with(Span.wrap(spanContext)), carrierMap, Map::put);
        String traceparent = carrierMap.get(TRACEPARENT_HEADER);
        if (traceparent != null) {
            headers.put(TRACEPARENT_HEADER, traceparent);
        }
    }

    /**
     * 仅从受控内部来源提取外部 traceparent。
     *
     * <p>默认 trustedSources 为空，任何用户请求头都不能伪造父上下文；
     * 非法或缺失头一律返回 null，由调用方创建安全新 root。
     */
    public ObservationIdRules.Traceparent extractTrustedParent(Map<String, String> headers) {
        if (headers == null || trustedSources.isEmpty()) {
            return null;
        }
        String source = headers.get(TRUSTED_SOURCE_HEADER);
        if (source == null || !trustedSources.contains(source)) {
            return null;
        }
        String traceparent = headers.get(TRACEPARENT_HEADER);
        if (traceparent == null || traceparent.length() != 55) {
            return null;
        }
        return ObservationIdRules.parseTraceparent(traceparent);
    }

    /** 显式包装跨线程或后台任务，保证 finally 关闭并恢复调用方上下文。 */
    public void runWith(TraceContextCarrier carrier, Runnable task) {
        try (ObservationScope ignored = activate(carrier)) {
            task.run();
        }
    }

    public <T> T callWith(TraceContextCarrier carrier, Callable<T> task) throws Exception {
        try (ObservationScope ignored = activate(carrier)) {
            return task.call();
        }
    }

    private static TraceFlags traceFlags(TraceContextCarrier carrier) {
        return "01".equals(carrier.getTraceFlags()) ? TraceFlags.getSampled() : TraceFlags.getDefault();
    }

    private static TraceContextCarrier withSafeBusinessIds(TraceContextCarrier carrier, Map<String, String> values) {
        TraceContextCarrier result = carrier;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            if (BUSINESS_ID_FIELDS.contains(key) && ObservationIdRules.validId(entry.getValue())) {
                try {
                    result = result.withBusinessId(key, entry.getValue());
                } catch (IllegalArgumentException rejected) {
                    // 非法业务 ID 只忽略，不把原始值写入 MDC 或日志。
                }
            }
        }
        return result;
    }

    private static void applyMdc(TraceContextCarrier carrier) {
        // 新的执行关联必须先清空受控键，避免上层残留的业务 ID 串入本次执行。
        MDC.remove(MDC_REQUEST_ID);
        MDC.remove(MDC_TRACE_ID);
        MDC.remove(MDC_SPAN_ID);
        for (String field : BUSINESS_ID_FIELDS) {
            MDC.remove(field);
        }
        MDC.put(MDC_REQUEST_ID, carrier.getRequestId());
        MDC.put(MDC_TRACE_ID, carrier.getTraceId());
        MDC.put(MDC_SPAN_ID, carrier.getSpanId());
        putIfPresent("conversationId", carrier.getConversationId());
        putIfPresent("agentRunId", carrier.getAgentRunId());
        putIfPresent("evaluationRunId", carrier.getEvaluationRunId());
        putIfPresent("turnId", carrier.getTurnId());
        putIfPresent("sampleId", carrier.getSampleId());
        putIfPresent("attemptId", carrier.getAttemptId());
        putIfPresent("retryOf", carrier.getRetryOf());
        putIfPresent("sourceAttemptId", carrier.getSourceAttemptId());
    }

    private static void putIfPresent(String key, String value) {
        if (value != null) {
            MDC.put(key, value);
        }
    }

    /** 作用域句柄，关闭时恢复原 OTel Context 与 MDC，可重复调用且幂等。 */
    public final class ObservationScope implements AutoCloseable {
        private final Scope otelScope;
        private final Map<String, String> previousMdc;
        private boolean closed;

        private ObservationScope(Scope otelScope, Map<String, String> previousMdc) {
            this.otelScope = otelScope;
            this.previousMdc = previousMdc;
        }

        public TraceContextCarrier carrier() {
            return current();
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                otelScope.close();
            } finally {
                if (previousMdc == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(new LinkedHashMap<>(previousMdc));
                }
            }
        }
    }
}
