package com.commerce.dataagent.integration.chat;

import com.commerce.dataagent.domain.dto.agent.ChatContext;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 每笔 HTTP 模型调用恰好一个 generation，属性安全且 usage 缺失不写零。 */
class ModelGenerationObservabilityTest {

    private static final String SECRET = "SECRET_PROBE_71cd";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ObservationContext context = new ObservationContext(Set.of());
    private final ObservationRecorder recorder = new ObservationRecorder(context);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void oneHttpCallProducesExactlyOneGenerationWithoutBodyOrUsage() throws Exception {
        AtomicReference<String> content = new AtomicReference<>("回答包含 " + SECRET);
        AtomicInteger status = new AtomicInteger(200);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] response = status.get() == 200
                    ? JSON.writeValueAsBytes(Map.of("id", "test", "object", "chat.completion", "created", 0,
                            "model", "test-model", "choices", List.of(Map.of("index", 0,
                                    "message", Map.of("role", "assistant", "content", content.get()),
                                    "finish_reason", "stop"))))
                    : "provider error".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            RemoteChatAgentModel model = new RemoteChatAgentModel(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                    "test", "test-model", false, recorder);
            try (ObservationContext.ObservationScope ignored = context.start("req-model", null, null)) {
                assertThat(model.reply("问题 " + SECRET, new ChatContext()))
                        .contains(SECRET); // 业务正文照常返回，遥测不得包含。
            }
            assertThat(recorder.spans()).hasSize(1);
            ObservationRecorder.ObservationSpan span = recorder.spans().get(0);
            assertThat(span.name()).isEqualTo("model.generation");
            assertThat(span.kind()).isEqualTo("GENERATION");
            assertThat(span.status()).isEqualTo("OK");
            assertThat(span.attributes()).containsEntry("gen_ai.request.model", "test-model")
                    .containsEntry("gen_ai.operation.name", "chat")
                    .doesNotContainKeys("gen_ai.usage.input_tokens", "gen_ai.usage.output_tokens");
            assertThat(JSON.writeValueAsString(span)).doesNotContain(SECRET);
            assertThat(context.current()).isNull();

            status.set(500);
            try (ObservationContext.ObservationScope ignored = context.start("req-model-fail", null, null)) {
                assertThatThrownBy(() -> model.reply("问题", new ChatContext()))
                        .isInstanceOf(RuntimeException.class);
            }
            List<ObservationRecorder.ObservationSpan> failed = recorder.spans().stream()
                    .filter(item -> "ERROR".equals(item.status())).toList();
            assertThat(failed).hasSize(1);
            assertThat(failed.get(0).attributes()).containsEntry("commerce.error.code", "MODEL_UNAVAILABLE");
        } finally {
            server.stop(0);
        }
    }
}
