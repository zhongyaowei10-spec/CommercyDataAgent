package com.commerce.dataagent.config;

import com.commerce.dataagent.domain.rule.observability.DebugAuthorizationRules;
import com.commerce.dataagent.integration.observability.ObservabilityLogEncoder;
import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import com.commerce.dataagent.mapper.evaluation.DebugSessionAuditMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 受控管理员命令与正文默认禁用的安全门槛。 */
class DebugSessionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");
    private static final String SECRET = "SECRET_PROBE_71cd";

    private final DebugAuthorizationRules.ReviewManifest manifest = new DebugAuthorizationRules.ReviewManifest(
            "approval-1", "reviewer-a", "dataset-v3", "sample-17",
            "a".repeat(64), "baseline-v1", "b".repeat(64), "space-1", "V1", true,
            Set.of("QUESTION", "FINAL_ANSWER", "REVIEWED_CONTEXT", "RENDERED_PROMPT"));

    private final DebugAuthorizationRules.SampleBinding binding = new DebugAuthorizationRules.SampleBinding(
            "dataset-v3", "sample-17", "a".repeat(64), "baseline-v1", "b".repeat(64),
            "space-1", "V1", "DEVELOPMENT", true, false);

    @Test
    void bodyRemainsDisabledUntilRealRetentionCapabilityIsVerified() {
        DebugSessionAuditMapper audit = mock(DebugSessionAuditMapper.class);
        DebugSessionService service = new DebugSessionService(audit, false, logger());
        service.open(manifest, "admin-a", NOW, NOW.plus(Duration.ofHours(1)));

        assertThat(service.authorizeBody(manifest, binding, NOW, Map.of()).reasonCode())
                .isEqualTo("BODY_EXPORT_NOT_READY");
        verify(audit).record(org.mockito.ArgumentMatchers.eq("approval-1"),
                org.mockito.ArgumentMatchers.eq("admin-a"), org.mockito.ArgumentMatchers.eq("OPEN"),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(manifest.fingerprint()),
                org.mockito.ArgumentMatchers.eq("AUTHORIZED"));
    }

    @Test
    void revocationAndForgedHeadersAreRejectedWithMetadataOnlyAudit() {
        DebugSessionAuditMapper audit = mock(DebugSessionAuditMapper.class);
        DebugSessionService service = new DebugSessionService(audit, true, logger());
        service.open(manifest, "admin-a", NOW, NOW.plus(Duration.ofHours(1)));
        assertThat(service.authorizeBody(manifest, binding, NOW, Map.of()).allowed()).isTrue();
        assertThat(service.authorizeBody(manifest, binding, NOW,
                Map.of("X-Commerce-Debug-Body", "true")).reasonCode()).isEqualTo("FORGED_HEADER");

        service.revoke("approval-1", "admin-a");
        assertThat(service.authorizeBody(manifest, binding, NOW, Map.of()).reasonCode())
                .isEqualTo("SESSION_REVOKED");

        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(audit).record(org.mockito.ArgumentMatchers.eq("approval-1"),
                org.mockito.ArgumentMatchers.eq("admin-a"), org.mockito.ArgumentMatchers.eq("REVOKE"),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(manifest.fingerprint()), reason.capture());
        assertThat(reason.getValue()).doesNotContain(SECRET);
    }

    private StructuredRuntimeLogger logger() {
        return new StructuredRuntimeLogger(LoggerFactory.getLogger("com.commerce.dataagent.observability"),
                new ObservabilityLogEncoder());
    }
}
