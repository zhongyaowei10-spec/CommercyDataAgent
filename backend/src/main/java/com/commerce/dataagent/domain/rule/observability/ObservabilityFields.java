package com.commerce.dataagent.domain.rule.observability;

import java.util.Set;

/**
 * 日志事件与 OTLP 属性的显式白名单；与 Python Worker 的 observability.py 保持同源定义。
 *
 * <p>白名单之外的键直接拒绝，不做哈希、截断或"先序列化再删字段"。
 */
public final class ObservabilityFields {

    public static final int MAX_EVENT_BYTES = 16384;
    public static final int MAX_MESSAGE_LENGTH = 512;
    public static final int MAX_STACK_FRAMES = 8;

    public static final Set<String> LOG_FIELD_WHITELIST = Set.of(
            "timestamp", "service", "environment", "level", "event", "outcome", "durationMs",
            "errorCode", "requestId", "traceId", "spanId", "conversationId", "agentRunId",
            "evaluationRunId", "turnId", "sampleId", "attemptId", "retryOf", "sourceAttemptId",
            "nodeName", "nodeInvocationIndex", "route", "phase", "status", "reasonCode",
            "httpStatus", "version", "spaceId", "releaseVersion", "schemaVersion",
            "retrievalSource", "retrievalDomain", "retrievalMethod", "k", "resultCount",
            "rowCount", "truncated", "modelCallCount", "generationCount", "toolRoundCount",
            "toolCallCount", "repairCount", "usageInputTokens", "usageOutputTokens",
            "metricId", "metricVersion", "engineVersion", "judgeConfigHash", "scoreStatus",
            "message", "errorType", "stackFrames");

    public static final Set<String> BUSINESS_ID_FIELDS = Set.of(
            "conversationId", "agentRunId", "evaluationRunId", "turnId", "sampleId",
            "attemptId", "retryOf", "sourceAttemptId");

    public static final Set<String> EXPORT_ATTRIBUTE_WHITELIST = Set.of(
            "commerce.service", "commerce.environment", "commerce.event", "commerce.outcome",
            "commerce.error.code", "commerce.duration.ms", "commerce.request.id",
            "commerce.trace.id", "commerce.node.name", "commerce.node.invocation_index",
            "commerce.agent_run.id", "commerce.evaluation_run.id", "commerce.conversation.id",
            "commerce.turn.id", "commerce.sample.id", "commerce.attempt.id",
            "commerce.retry_of", "commerce.source_attempt.id", "commerce.route",
            "commerce.phase", "commerce.status", "commerce.reason.code",
            "commerce.metric.id", "commerce.metric.version", "commerce.engine.version",
            "commerce.judge_config.hash", "commerce.score.status", "commerce.model.call_count",
            "commerce.generation.count", "commerce.tool.round_count", "commerce.tool.call_count",
            "commerce.repair.count", "commerce.retrieval.source", "commerce.retrieval.domain",
            "commerce.retrieval.method", "commerce.space.id", "commerce.release.version",
            "commerce.schema.version", "commerce.result.count", "commerce.row.count",
            "commerce.truncated", "gen_ai.operation.name", "gen_ai.system", "gen_ai.request.model",
            "gen_ai.usage.input_tokens", "gen_ai.usage.output_tokens");

    public static final Set<String> BLOCKED_EXPORT_PREFIXES = Set.of(
            "http.url", "http.request.header", "http.response.header", "http.query",
            "db.statement", "db.query.text", "db.system", "gen_ai.prompt", "gen_ai.completion",
            "gen_ai.system.message", "gen_ai.user.message", "gen_ai.assistant.message",
            "gen_ai.tool.message", "messaging.", "url.full", "server.address");

    private ObservabilityFields() {
    }

    public static boolean isAllowedExportAttribute(String key) {
        if (key == null || !EXPORT_ATTRIBUTE_WHITELIST.contains(key)) {
            return false;
        }
        for (String prefix : BLOCKED_EXPORT_PREFIXES) {
            if (key.startsWith(prefix)) {
                return false;
            }
        }
        return true;
    }
}
