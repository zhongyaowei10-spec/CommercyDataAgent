package com.commerce.dataagent.integration.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** 框架与第三方日志经 Logback 白名单编码后不得泄漏任何正文或凭据。 */
class StructuredLogEncoderTest {

    private static final String SECRET = "SECRET_PROBE_71cd";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final StructuredLogEncoder encoder = new StructuredLogEncoder();

    private LoggingEvent event(String message, Map<String, String> mdc) {
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("org.springframework.web");
        event.setLevel(Level.INFO);
        event.setMessage(message);
        event.setMDCPropertyMap(mdc);
        return event;
    }

    @Test
    void thirdPartyMessageIsFoldedIntoStaticEventName() {
        String line = new String(encoder.encode(event("model response " + SECRET, Map.of())), StandardCharsets.UTF_8);
        assertThat(line.trim()).doesNotContain(SECRET, "\n", "\r");
        assertThat(line.trim().endsWith("}")).isTrue();
        Map<?, ?> parsed = JSON.readValue(line, Map.class);
        assertThat(parsed.get("event")).isEqualTo("app.log");
        assertThat(parsed.get("level")).isEqualTo("INFO");
        assertThat(parsed.get("service")).isEqualTo("commerce-dataagent");
        assertThat(parsed.get("timestamp")).isNotNull();
    }

    @Test
    void staticEventNameAndCorrelationArePreserved() {
        String line = new String(encoder.encode(event("score.completed",
                Map.of(ObservationContext.MDC_REQUEST_ID, "req-1",
                        ObservationContext.MDC_TRACE_ID, "4bf92f3577b34da6a3ce929d0e0e4736",
                        ObservationContext.MDC_SPAN_ID, "00f067aa0ba902b7"))), StandardCharsets.UTF_8);
        Map<?, ?> parsed = JSON.readValue(line, Map.class);
        assertThat(parsed.get("event")).isEqualTo("score.completed");
        assertThat(parsed.get("requestId")).isEqualTo("req-1");
        assertThat(parsed.get("traceId")).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    }

    @Test
    void structuredJsonWithForbiddenFieldDegradesWithoutBypass() {
        String json = "{\"event\":\"agent.turn.completed\",\"question\":\"" + SECRET + "\"}";
        String line = new String(encoder.encode(event(json, Map.of())), StandardCharsets.UTF_8);
        assertThat(line).doesNotContain(SECRET);
        assertThat(line).contains("observability.redaction_failed");
    }
}
