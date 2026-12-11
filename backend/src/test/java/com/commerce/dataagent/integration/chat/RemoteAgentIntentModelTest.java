package com.commerce.dataagent.integration.chat;

import com.commerce.dataagent.domain.dto.agent.AgentConditions;
import com.commerce.dataagent.domain.dto.agent.AgentIntentCandidate;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemoteAgentIntentModelTest {
    @Test
    void deepseekDisablesThinkingToReserveTokensForStructuredOutput() {
        org.springframework.ai.openai.OpenAiChatOptions options =
                RemoteAgentIntentModel.chatOptions("https://api.deepseek.com", "key", "deepseek-flash", 30);
        assertEquals(Map.of("type", "disabled"), options.getExtraBody().get("thinking"));
        assertNull(RemoteAgentIntentModel.chatOptions("http://127.0.0.1:12345/v1", "key", "other", 30)
                .getExtraBody());
    }
    @Test
    void actualChatClientSendsSchemaAndParsesTypedCandidateThroughCompatibleEndpoint() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String candidate = """
                    {"intent":"QUERY","metric":"paidAmount","overrides":["metric"]}
                    """;
            byte[] response = JsonMapper.builder().build().writeValueAsBytes(Map.of(
                    "id", "test", "object", "chat.completion", "created", 0, "model", "test-model",
                    "choices", List.of(Map.of("index", 0, "message", Map.of("role", "assistant", "content", candidate),
                            "finish_reason", "stop"))));
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            RemoteAgentIntentModel model = new RemoteAgentIntentModel("http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                    "test-only-key", "test-model", 3, 1, Clock.systemUTC());
            AgentIntentCandidate candidate = model.parse("按实付", new AgentConditions(), List.of());
            assertEquals("paidAmount", candidate.getMetric());
            assertEquals(List.of("metric"), candidate.getOverrides());
            assertTrue(body.get().contains("test-model"));
            assertTrue(body.get().contains("overrides"));
        } finally { server.stop(0); }
    }

    @Test
    void unconfiguredModelIsExplicitFailure() {
        RemoteAgentIntentModel model = new RemoteAgentIntentModel("", "", "", 3, 1, Clock.systemUTC());
        assertThrows(IllegalStateException.class, () -> model.parse("本周实付", new AgentConditions(), List.of()));
    }
}
