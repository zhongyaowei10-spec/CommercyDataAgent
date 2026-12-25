package com.commerce.dataagent.integration.observability;

import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 关联载体生命周期：异步交错、异常清理、可信来源与入口安全。 */
class ObservationContextTest {

    private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN = "00f067aa0ba902b7";

    @BeforeEach
    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void nestedScopesRestoreExactPreviousMdc() {
        ObservationContext context = new ObservationContext(Set.of());
        MDC.put("existing", "keep");

        try (ObservationContext.ObservationScope outer = context.start("req-A", null,
                Map.of("agentRunId", "run-1", "conversationId", "conv-1"))) {
            TraceContextCarrier first = outer.carrier();
            assertThat(first).isNotNull();
            assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isEqualTo("req-A");
            assertThat(MDC.get("agentRunId")).isEqualTo("run-1");

            try (ObservationContext.ObservationScope inner = context.start("req-B", null,
                    Map.of("evaluationRunId", "eval-1"))) {
                assertThat(inner.carrier()).isNotNull();
                assertThat(inner.carrier().getTraceId()).isNotEqualTo(first.getTraceId());
                assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isEqualTo("req-B");
                assertThat(MDC.get("agentRunId")).isNull();
                assertThat(MDC.get("evaluationRunId")).isEqualTo("eval-1");
            }

            // 独立作用域退出时恢复外层 MDC 快照，包含外层业务标识。
            assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isEqualTo("req-A");
            assertThat(MDC.get("agentRunId")).isEqualTo("run-1");
            assertThat(MDC.get("evaluationRunId")).isNull();
        }

        assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isNull();
        assertThat(MDC.get("existing")).isEqualTo("keep");
        assertThat(context.current()).isNull();
    }

    @Test
    void exceptionInScopeStillCleansMdcAndContext() {
        ObservationContext context = new ObservationContext(Set.of());

        assertThatThrownBy(() -> {
            try (ObservationContext.ObservationScope ignored = context.start("req-err", null, null)) {
                assertThat(MDC.get(ObservationContext.MDC_TRACE_ID)).isNotNull();
                throw new IllegalStateException("business failure");
            }
        }).isInstanceOf(IllegalStateException.class);

        assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isNull();
        assertThat(context.current()).isNull();
    }

    @Test
    void concurrentRequestsDoNotCrossTraceOrMdc() throws Exception {
        ObservationContext context = new ObservationContext(Set.of());
        CountDownLatch bothInside = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(() -> inScope(context, "req-1", bothInside, release));
            Future<String> second = pool.submit(() -> inScope(context, "req-2", bothInside, release));
            assertThat(bothInside.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("req-1");
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("req-2");
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(MDC.get(ObservationContext.MDC_REQUEST_ID)).isNull();
    }

    private String inScope(ObservationContext context, String requestId,
            CountDownLatch bothInside, CountDownLatch release) throws Exception {
        try (ObservationContext.ObservationScope ignored = context.start(requestId, null, null)) {
            bothInside.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return MDC.get(ObservationContext.MDC_REQUEST_ID);
        }
    }

    @Test
    void externalTraceparentIsIgnoredUnlessTrustedSourceMatches() {
        Map<String, String> headers = new HashMap<>();
        headers.put(ObservationContext.TRACEPARENT_HEADER, "00-" + TRACE + "-" + SPAN + "-01");
        headers.put(ObservationContext.TRUSTED_SOURCE_HEADER, "untrusted-client");

        ObservationContext closed = new ObservationContext(Set.of());
        assertThat(closed.extractTrustedParent(headers)).isNull();
        closed.start("req-local", closed.extractTrustedParent(headers), null).close();

        ObservationContext trusted = new ObservationContext(Set.of("internal-evaluation"));
        assertThat(trusted.extractTrustedParent(headers)).isNull();
        headers.put(ObservationContext.TRUSTED_SOURCE_HEADER, "internal-evaluation");
        ObservationIdRules.Traceparent parent = trusted.extractTrustedParent(headers);
        assertThat(parent).isNotNull();
        assertThat(parent.traceId()).isEqualTo(TRACE);

        headers.put(ObservationContext.TRACEPARENT_HEADER, "00-" + TRACE + "-" + SPAN + "-01\nX-Evil: 1");
        assertThat(trusted.extractTrustedParent(headers)).isNull();
    }

    @Test
    void injectedTraceparentUsesCurrentSpanAndMatchesW3cFormat() {
        ObservationContext context = new ObservationContext(Set.of());
        Map<String, String> headers = new HashMap<>();
        try (ObservationContext.ObservationScope ignored = context.start("req-out", null, null)) {
            context.injectTraceparent(headers);
        }
        String traceparent = headers.get("traceparent");
        assertThat(traceparent).isNotNull();
        ObservationIdRules.Traceparent parsed = ObservationIdRules.parseTraceparent(traceparent);
        assertThat(parsed).isNotNull();
        assertThat(parsed.traceId()).hasSize(32);
        assertThat(parsed.parentSpanId()).hasSize(16);
    }

    @Test
    void carrierIsMetadataOnlyAndRejectsIllegalBusinessIds() {
        ObservationContext context = new ObservationContext(Set.of());
        try (ObservationContext.ObservationScope ignored = context.start("req-safe", null,
                Map.of("agentRunId", "run-1", "question", "SECRET_PROBE_9a", "sampleId", "bad\nid"))) {
            TraceContextCarrier carrier = context.current();
            assertThat(carrier).isNotNull();
            assertThat(carrier.getAgentRunId()).isEqualTo("run-1");
            assertThat(carrier.getSampleId()).isNull();
            assertThat(MDC.get("question")).isNull();
        }

        assertThatThrownBy(() -> TraceContextCarrier.builder()
                .requestId("req\ninject").traceId(TRACE).spanId(SPAN).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("INVALID_REQUEST_ID");
    }

    @Test
    void correlationNeverBecomesModelInputOrPersistentGraphState() {
        for (Class<?> type : new Class<?>[]{
                com.commerce.dataagent.domain.dto.agent.AgentRunState.class,
                com.commerce.dataagent.integration.evaluation.ScoreRequest.class}) {
            assertThat(type.getDeclaredFields())
                    .noneMatch(field -> field.getName().toLowerCase(java.util.Locale.ROOT)
                            .contains("trace") || field.getName().toLowerCase(java.util.Locale.ROOT)
                            .contains("correlation") || field.getName().toLowerCase(java.util.Locale.ROOT)
                            .contains("mdc"));
        }
    }
}
