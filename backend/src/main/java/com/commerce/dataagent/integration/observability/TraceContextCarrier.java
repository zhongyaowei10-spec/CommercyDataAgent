package com.commerce.dataagent.integration.observability;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import lombok.Builder;
import lombok.Getter;

/**
 * 可序列化的观测关联载体，仅保存受控标识，绝不持有活 Context 或 Span 对象。
 *
 * <p>用于 MDC、OTel Context、跨线程/后台任务包装及跨语言 traceparent 注入；
 * 不进入模型输入，也不写入持久化 Graph 状态或正式业务审计正文。
 */
@Getter
public final class TraceContextCarrier {

    private final String requestId;
    private final String traceId;
    private final String spanId;
    private final String traceFlags;
    private final String conversationId;
    private final String agentRunId;
    private final String evaluationRunId;
    private final String turnId;
    private final String sampleId;
    private final String attemptId;
    private final String retryOf;
    private final String sourceAttemptId;

    @Builder(toBuilder = true)
    private TraceContextCarrier(String requestId, String traceId, String spanId, String traceFlags,
            String conversationId, String agentRunId, String evaluationRunId, String turnId,
            String sampleId, String attemptId, String retryOf, String sourceAttemptId) {
        if (!ObservationIdRules.validId(requestId)) {
            throw new IllegalArgumentException("INVALID_REQUEST_ID");
        }
        if (!ObservationIdRules.validTraceId(traceId) || !ObservationIdRules.validSpanId(spanId)) {
            throw new IllegalArgumentException("INVALID_TRACE_CONTEXT");
        }
        this.requestId = requestId;
        this.traceId = traceId;
        this.spanId = spanId;
        this.traceFlags = traceFlags == null || traceFlags.isBlank() ? "00" : traceFlags;
        if (!"00".equals(this.traceFlags) && !"01".equals(this.traceFlags)) {
            throw new IllegalArgumentException("INVALID_TRACE_FLAGS");
        }
        this.conversationId = verifyOptional("INVALID_CONVERSATION_ID", conversationId);
        this.agentRunId = verifyOptional("INVALID_AGENT_RUN_ID", agentRunId);
        this.evaluationRunId = verifyOptional("INVALID_EVALUATION_RUN_ID", evaluationRunId);
        this.turnId = verifyOptional("INVALID_TURN_ID", turnId);
        this.sampleId = verifyOptional("INVALID_SAMPLE_ID", sampleId);
        this.attemptId = verifyOptional("INVALID_ATTEMPT_ID", attemptId);
        this.retryOf = verifyOptional("INVALID_RETRY_OF", retryOf);
        this.sourceAttemptId = verifyOptional("INVALID_SOURCE_ATTEMPT_ID", sourceAttemptId);
    }

    public String traceparent() {
        return ObservationIdRules.formatTraceparent(traceId, spanId, traceFlags);
    }

    public TraceContextCarrier withBusinessId(String field, String value) {
        String checked = verifyOptional("INVALID_BUSINESS_ID", value);
        switch (field) {
            case "conversationId":
                return toBuilder().conversationId(checked).build();
            case "agentRunId":
                return toBuilder().agentRunId(checked).build();
            case "evaluationRunId":
                return toBuilder().evaluationRunId(checked).build();
            case "turnId":
                return toBuilder().turnId(checked).build();
            case "sampleId":
                return toBuilder().sampleId(checked).build();
            case "attemptId":
                return toBuilder().attemptId(checked).build();
            case "retryOf":
                return toBuilder().retryOf(checked).build();
            case "sourceAttemptId":
                return toBuilder().sourceAttemptId(checked).build();
            default:
                throw new IllegalArgumentException("UNKNOWN_BUSINESS_ID");
        }
    }

    private static String verifyOptional(String code, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!ObservationIdRules.validId(value)) {
            throw new IllegalArgumentException(code);
        }
        return value;
    }
}
