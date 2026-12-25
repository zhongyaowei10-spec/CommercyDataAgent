package com.commerce.dataagent.domain.rule.observability;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 关联标识与 W3C traceparent 的严格入口校验。 */
class ObservationIdRulesTest {

    private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN = "00f067aa0ba902b7";

    @Test
    void acceptsOnlySafeIdentifiers() {
        assertThat(ObservationIdRules.validId("run_a-1.2")).isTrue();
        assertThat(ObservationIdRules.validId("")).isFalse();
        assertThat(ObservationIdRules.validId("a\nX-Evil: 1")).isFalse();
        assertThat(ObservationIdRules.validId("a\rb")).isFalse();
        assertThat(ObservationIdRules.validId("a b")).isFalse();
        assertThat(ObservationIdRules.validId("a".repeat(101))).isFalse();
        assertThat(ObservationIdRules.validId("_leading")).isFalse();
    }

    @Test
    void parsesStrictW3cTraceparentAndRejectsForgery() {
        ObservationIdRules.Traceparent parsed = ObservationIdRules.parseTraceparent(
                "00-" + TRACE + "-" + SPAN + "-01");
        assertThat(parsed).isNotNull();
        assertThat(parsed.traceId()).isEqualTo(TRACE);
        assertThat(parsed.parentSpanId()).isEqualTo(SPAN);
        assertThat(parsed.traceFlags()).isEqualTo("01");

        assertThat(ObservationIdRules.parseTraceparent("00-" + TRACE + "-" + SPAN + "-01\nX-Evil: 1")).isNull();
        assertThat(ObservationIdRules.parseTraceparent("00-" + "0".repeat(32) + "-" + SPAN + "-01")).isNull();
        assertThat(ObservationIdRules.parseTraceparent("00-" + TRACE + "-" + "0".repeat(16) + "-01")).isNull();
        assertThat(ObservationIdRules.parseTraceparent("00-" + TRACE.toUpperCase() + "-" + SPAN + "-01")).isNull();
        assertThat(ObservationIdRules.parseTraceparent("ff-" + TRACE + "-" + SPAN + "-01-extra")).isNull();
    }

    @Test
    void generatedIdentifiersAreUniqueAndValid() {
        assertThat(ObservationIdRules.validTraceId(ObservationIdRules.newTraceId())).isTrue();
        assertThat(ObservationIdRules.validSpanId(ObservationIdRules.newSpanId())).isTrue();
        assertThat(ObservationIdRules.validId(ObservationIdRules.newRequestId())).isTrue();
        assertThat(ObservationIdRules.newTraceId()).isNotEqualTo(ObservationIdRules.newTraceId());
        assertThat(ObservationIdRules.formatTraceparent(TRACE, SPAN, "01"))
                .isEqualTo("00-" + TRACE + "-" + SPAN + "-01");
    }
}
