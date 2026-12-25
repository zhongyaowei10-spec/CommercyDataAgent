package com.commerce.dataagent.integration.evaluation;

import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 内网评分 Worker 的受控 HTTP 客户端：Bearer 服务鉴权、有限超时、响应大小与协议严格校验。
 *
 * <p>调用前后不记录正文、密钥或原始供应商错误；响应关联键、评分与冻结评判配置摘要不符时
 * 返回受控错误码，绝不把失败转换为伪造数值。仅追加 W3C traceparent 与 CLIENT span，
 * 不改 ScoreRequest/ScoreResponse JSON 契约，也不透传任意 baggage 或调试权限。
 */
@Component
public class RagasClient {
    public static final int MAX_RESPONSE_BYTES = 262144;
    private static final int MIN_TIMEOUT_SECONDS = 1;
    private static final int MAX_TIMEOUT_SECONDS = 120;

    private final EvaluationScoringProperties properties;
    private final EvaluationScoreProtocol protocol = new EvaluationScoreProtocol();
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient client;
    private final ObservationContext observationContext;
    private final ObservationRecorder recorder;

    @Autowired
    public RagasClient(EvaluationScoringProperties properties, ObservationContext observationContext,
            ObservationRecorder recorder) {
        this(properties, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build(), observationContext, recorder);
    }

    RagasClient(EvaluationScoringProperties properties) {
        this(properties, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build(),
                new ObservationContext(java.util.Set.of()), new ObservationRecorder(new ObservationContext(java.util.Set.of())));
    }

    RagasClient(EvaluationScoringProperties properties, HttpClient client) {
        this(properties, client, new ObservationContext(java.util.Set.of()),
                new ObservationRecorder(new ObservationContext(java.util.Set.of())));
    }

    RagasClient(EvaluationScoringProperties properties, HttpClient client,
            ObservationContext observationContext, ObservationRecorder recorder) {
        this.properties = properties;
        this.client = client;
        this.observationContext = observationContext;
        this.recorder = recorder;
    }

    public ScoreResponse score(ScoreRequest request, String expectedJudgeConfigHash, String expectedEngineVersion) {
        if (request == null || expectedJudgeConfigHash == null || expectedEngineVersion == null) {
            throw new RagasClientException("UNSUPPORTED_PROTOCOL");
        }
        ObservationRecorder.SpanHandle span = recorder == null ? null : recorder.start("ragas.score.client", "CLIENT",
                Map.of("commerce.evaluation_run.id", request.runId(),
                        "commerce.sample.id", request.sampleId(),
                        "commerce.attempt.id", request.attemptId(),
                        "commerce.metric.id", request.metricId(),
                        "commerce.metric.version", request.metricVersion(),
                        "commerce.judge_config.hash", expectedJudgeConfigHash,
                        "commerce.outcome", "UNKNOWN"));
        try {
            ScoreResponse parsed = scoreInternal(request, expectedJudgeConfigHash, expectedEngineVersion, span);
            if (span != null) {
                span.setOutcome(parsed.status());
                span.setAttribute("commerce.score.status", parsed.status());
                span.setAttribute("commerce.reason.code", parsed.reason());
            }
            return parsed;
        } catch (RagasClientException failure) {
            if (span != null) {
                span.markError(failure.getReason());
            }
            throw failure;
        } finally {
            if (span != null) {
                span.close();
            }
        }
    }

    private ScoreResponse scoreInternal(ScoreRequest request, String expectedJudgeConfigHash,
            String expectedEngineVersion, ObservationRecorder.SpanHandle span) {
        URI endpoint = endpoint();
        if (properties.getWorkerToken() == null || properties.getWorkerToken().isBlank()) {
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        }
        int timeout = properties.getWorkerTimeoutSeconds();
        if (timeout < MIN_TIMEOUT_SECONDS || timeout > MAX_TIMEOUT_SECONDS) {
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        }
        String payload;
        try {
            payload = json.writeValueAsString(request);
            protocol.readRequest(payload);
        } catch (RuntimeException invalid) {
            throw new RagasClientException("UNSUPPORTED_PROTOCOL");
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(timeout))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + properties.getWorkerToken())
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
        if (observationContext != null) {
            Map<String, String> propagation = new HashMap<>();
            observationContext.injectTraceparent(propagation);
            String traceparent = propagation.get(ObservationContext.TRACEPARENT_HEADER);
            if (traceparent != null) {
                builder.header(ObservationContext.TRACEPARENT_HEADER, traceparent);
            }
        }
        HttpRequest httpRequest = builder.build();
        long deadlineNanos = System.nanoTime() + Duration.ofSeconds(timeout).toNanos();
        HttpResponse<InputStream> response;
        try {
            response = client.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException timeoutFailure) {
            throw new RagasClientException("JUDGE_TIMEOUT");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        } catch (IOException unavailable) {
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        }
        byte[] body;
        try (InputStream stream = response.body()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                if (System.nanoTime() > deadlineNanos) {
                    throw new RagasClientException("JUDGE_TIMEOUT");
                }
                total += read;
                if (total > MAX_RESPONSE_BYTES) {
                    throw new RagasClientException("INVALID_OUTPUT");
                }
                output.write(buffer, 0, read);
            }
            body = output.toByteArray();
        } catch (IOException unavailable) {
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        }
        int status = response.statusCode();
        if (status != 200) {
            throw new RagasClientException(statusReason(status));
        }
        ScoreResponse parsed;
        try {
            parsed = protocol.readResponse(new String(body, StandardCharsets.UTF_8));
            protocol.requireMatching(request, parsed);
        } catch (RuntimeException invalid) {
            throw new RagasClientException("INVALID_OUTPUT");
        }
        if (!Objects.equals(expectedJudgeConfigHash, parsed.judgeConfigHash())
                || !Objects.equals(expectedEngineVersion, parsed.engineVersion())) {
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        }
        if (span != null) {
            span.setAttribute("commerce.score.status", parsed.status());
            span.setAttribute("commerce.reason.code", parsed.reason());
        }
        return parsed;
    }

    private URI endpoint() {
        String base = properties.getWorkerUrl() == null ? "" : properties.getWorkerUrl().trim();
        if (base.isEmpty()) {
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        }
        String url = base.endsWith("/v1/score") ? base : (base.endsWith("/") ? base + "v1/score" : base + "/v1/score");
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
            if (!("http".equals(scheme) || "https".equals(scheme)) || uri.getHost() == null
                    || uri.getUserInfo() != null) {
                throw new RagasClientException("JUDGE_UNAVAILABLE");
            }
            return uri;
        } catch (IllegalArgumentException invalid) {
            throw new RagasClientException("JUDGE_UNAVAILABLE");
        }
    }

    private String statusReason(int status) {
        if (status == 400 || status == 413 || status == 415 || status == 422) {
            return "UNSUPPORTED_PROTOCOL";
        }
        if (status == 408 || status == 504) {
            return "JUDGE_TIMEOUT";
        }
        return "JUDGE_UNAVAILABLE";
    }
}
