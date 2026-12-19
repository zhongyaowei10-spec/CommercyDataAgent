package com.commerce.dataagent.integration.evaluation;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Set;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** 隔离 Worker 的严格解析边界，不改变全局业务 Jackson 配置。 */
public final class EvaluationScoreProtocol {
    private static final int MAX_BYTES = 262144;
    private final JsonMapper json = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    public ScoreRequest readRequest(String payload) {
        try {
            return parseRequest(payload);
        } catch (RuntimeException invalid) {
            // Jackson 原始异常可能含输入片段，协议边界仅提供固定错误。
            throw new IllegalArgumentException("评分请求无效。");
        }
    }

    public ScoreResponse readResponse(String payload) {
        try {
            return parseResponse(payload);
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("评分响应无效。");
        }
    }

    private ScoreRequest parseRequest(String payload) {
        bounded(payload);
        ScoreRequest request = json.readValue(payload, ScoreRequest.class);
        require(request != null);
        identity(request.protocolVersion(), request.runId(), request.sampleId(), request.attemptId(),
                request.metricId(), request.metricVersion());
        text(request.question());
        require(request.response() != null && request.response().codePointCount(0, request.response().length()) <= 16000);
        identifier(request.judgeConfigId());
        require(request.retrievedContexts() != null && !request.retrievedContexts().isEmpty()
                && request.retrievedContexts().size() <= 64);
        for (String context : request.retrievedContexts()) {
            text(context);
        }
        return request;
    }

    private ScoreResponse parseResponse(String payload) {
        bounded(payload);
        ScoreResponse response = json.readValue(payload, ScoreResponse.class);
        require(response != null);
        identity(response.protocolVersion(), response.runId(), response.sampleId(), response.attemptId(),
                response.metricId(), response.metricVersion());
        identifier(response.engineVersion());
        require(response.judgeConfigHash() != null && response.judgeConfigHash().matches("[a-f0-9]{64}"));
        require(response.claims() != null && response.claims().size() <= 128);
        if ("SUCCESS".equals(response.status())) {
            require(response.score() != null && response.score().compareTo(BigDecimal.ZERO) >= 0
                    && response.score().compareTo(BigDecimal.ONE) <= 0);
            require("SCORED".equals(response.reason()) && !response.claims().isEmpty());
            int supported = 0;
            for (ScoreResponse.Claim claim : response.claims()) {
                require(claim != null && claim.supported() != null);
                text(claim.statement());
                if (claim.supported()) {
                    supported++;
                }
            }
            BigDecimal expected = BigDecimal.valueOf(supported)
                    .divide(BigDecimal.valueOf(response.claims().size()), 12, RoundingMode.HALF_UP);
            require(response.score().subtract(expected).abs().compareTo(new BigDecimal("0.000000001")) <= 0);
        } else {
            require(response.score() == null && response.claims().isEmpty());
            Set<String> reasons;
            if ("NOT_APPLICABLE".equals(response.status())) {
                reasons = Set.of("NO_CLAIMS", "NO_RESPONSE");
            } else {
                require("ERROR".equals(response.status()));
                reasons = Set.of("UNSUPPORTED_PROTOCOL", "JUDGE_TIMEOUT", "JUDGE_UNAVAILABLE", "INVALID_OUTPUT");
            }
            require(response.reason() != null && reasons.contains(response.reason()));
        }
        return response;
    }

    /** 防止另一任务或旧尝试的响应被写入本次分数。 */
    public void requireMatching(ScoreRequest request, ScoreResponse response) {
        require(Objects.equals(request.protocolVersion(), response.protocolVersion())
                && Objects.equals(request.runId(), response.runId())
                && Objects.equals(request.sampleId(), response.sampleId())
                && Objects.equals(request.attemptId(), response.attemptId())
                && Objects.equals(request.metricId(), response.metricId())
                && Objects.equals(request.metricVersion(), response.metricVersion()));
    }

    private void identity(Integer version, String run, String sample, String attempt, String metric, String metricVersion) {
        require(Integer.valueOf(1).equals(version) && "faithfulness".equals(metric) && "1".equals(metricVersion));
        identifier(run);
        identifier(sample);
        identifier(attempt);
    }

    private void identifier(String value) {
        require(value != null && value.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,99}"));
    }

    private void text(String value) {
        require(value != null && !value.isEmpty() && value.codePointCount(0, value.length()) <= 16000);
    }

    private void bounded(String payload) {
        require(payload != null && payload.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES);
    }

    private void require(boolean accepted) {
        if (!accepted) {
            // 不将未信任正文拼入异常，避免凭据或评判模型输出进入日志。
            throw new IllegalArgumentException("评分协议载荷无效。");
        }
    }
}
