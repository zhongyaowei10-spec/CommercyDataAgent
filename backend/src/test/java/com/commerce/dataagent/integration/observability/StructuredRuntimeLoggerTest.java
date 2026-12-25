package com.commerce.dataagent.integration.observability;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** 运行日志分级：正常业务冲突 INFO、依赖/格式 WARN、程序/持久化异常 ERROR。 */
class StructuredRuntimeLoggerTest {

    private static final String SECRET = "SECRET_PROBE_71cd";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void businessConflictIsInfoWithoutFailureClassification() {
        Logger delegate = mock(Logger.class);
        new StructuredRuntimeLogger(delegate, new ObservabilityLogEncoder())
                .info("checkout.conflict", "CONFLICT", 12, Map.of("phase", "PREVIEW"));

        ArgumentCaptor<String> line = ArgumentCaptor.forClass(String.class);
        verify(delegate).info(line.capture());
        verifyNoMoreInteractions(delegate);
        Map<?, ?> parsed = JSON.readValue(line.getValue(), Map.class);
        assertThat(parsed.get("level")).isEqualTo("INFO");
        assertThat(parsed.get("event")).isEqualTo("checkout.conflict");
        assertThat(parsed.get("outcome")).isEqualTo("CONFLICT");
        assertThat(parsed.get("phase")).isEqualTo("PREVIEW");
        assertThat(parsed.get("errorCode")).isNull();
    }

    @Test
    void dependencyOrFormatFailureIsWarnWithControlledCode() {
        Logger delegate = mock(Logger.class);
        new StructuredRuntimeLogger(delegate, new ObservabilityLogEncoder())
                .warn("model.invalid_output", "REJECTED", "INVALID_OUTPUT", 30,
                        Map.of("phase", "MODEL"));

        ArgumentCaptor<String> line = ArgumentCaptor.forClass(String.class);
        verify(delegate).warn(line.capture());
        verifyNoMoreInteractions(delegate);
        assertThat(line.getValue()).doesNotContain(SECRET);
        Map<?, ?> parsed = JSON.readValue(line.getValue(), Map.class);
        assertThat(parsed.get("level")).isEqualTo("WARN");
        assertThat(parsed.get("errorCode")).isEqualTo("INVALID_OUTPUT");
        assertThat(parsed.get("event")).isEqualTo("model.invalid_output");

        Logger rejected = mock(Logger.class);
        new StructuredRuntimeLogger(rejected, new ObservabilityLogEncoder())
                .warn("model.invalid_output", "REJECTED", "INVALID_OUTPUT", 30,
                        Map.of("question", "user " + SECRET));
        ArgumentCaptor<String> degraded = ArgumentCaptor.forClass(String.class);
        verify(rejected).warn(degraded.capture());
        assertThat(degraded.getValue()).doesNotContain(SECRET);
        assertThat(JSON.readValue(degraded.getValue(), Map.class).get("event"))
                .isEqualTo("observability.redaction_failed");
    }

    @Test
    void unexpectedExceptionIsErrorOnceWithSafeFramesOnly() {
        Logger delegate = mock(Logger.class);
        RuntimeException cause = new IllegalStateException("db credential " + SECRET);
        RuntimeException failure = new RuntimeException("prompt " + SECRET, cause);
        new StructuredRuntimeLogger(delegate, new ObservabilityLogEncoder())
                .error("turn.persist_failed", "PERSISTENCE_FAILED", 9, failure, Map.of());

        ArgumentCaptor<String> line = ArgumentCaptor.forClass(String.class);
        verify(delegate).error(line.capture());
        verifyNoMoreInteractions(delegate);
        assertThat(line.getValue()).doesNotContain(SECRET, "\n", "\r");
        Map<?, ?> parsed = JSON.readValue(line.getValue(), Map.class);
        assertThat(parsed.get("level")).isEqualTo("ERROR");
        assertThat(parsed.get("errorCode")).isEqualTo("PERSISTENCE_FAILED");
        assertThat(parsed.get("errorType")).isEqualTo("RuntimeException");
        assertThat(parsed.get("stackFrames")).asList().isNotEmpty();
    }

    @Test
    void logWriterFailureDoesNotPropagateToBusinessOrRecurse() {
        ch.qos.logback.core.OutputStreamAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.OutputStreamAppender<>();
        java.io.OutputStream broken = new java.io.OutputStream() {
            @Override
            public void write(int b) throws java.io.IOException {
                throw new java.io.IOException("disk unavailable");
            }
        };
        appender.setOutputStream(broken);
        appender.setEncoder(new StructuredLogEncoder());
        appender.start();

        ch.qos.logback.classic.spi.LoggingEvent event = new ch.qos.logback.classic.spi.LoggingEvent();
        event.setLoggerName("com.commerce.dataagent");
        event.setLevel(ch.qos.logback.classic.Level.ERROR);
        event.setMessage("turn.persist_failed");

        // 日志介质故障不外抛为支付/问答/评分重试，也不递归调用日志框架。
        org.assertj.core.api.Assertions.assertThatCode(() -> appender.doAppend(event)).doesNotThrowAnyException();
        appender.stop();
    }
}
