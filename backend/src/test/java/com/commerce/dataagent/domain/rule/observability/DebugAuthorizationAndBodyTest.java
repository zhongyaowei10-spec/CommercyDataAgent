package com.commerce.dataagent.domain.rule.observability;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 审核合成正文授权矩阵与永禁字段投影的 TDD 验收。 */
class DebugAuthorizationAndBodyTest {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");
    private static final String SECRET = "SECRET_PROBE_71cd";

    private final DebugAuthorizationRules.ReviewManifest manifest = new DebugAuthorizationRules.ReviewManifest(
            "approval-1", "reviewer-a", "dataset-v3", "sample-17",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "baseline-v1", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            "space-1", "V1", true, Set.of("QUESTION", "FINAL_ANSWER", "REVIEWED_CONTEXT", "RENDERED_PROMPT"));

    private final DebugAuthorizationRules.DebugSession session = new DebugAuthorizationRules.DebugSession(
            "approval-1", "admin-a", NOW.minus(Duration.ofHours(1)), NOW.plus(Duration.ofHours(1)),
            manifest.fingerprint(), false);

    private final DebugAuthorizationRules.SampleBinding binding = new DebugAuthorizationRules.SampleBinding(
            "dataset-v3", "sample-17",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "baseline-v1", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            "space-1", "V1", "DEVELOPMENT", true, false);

    @Test
    void exactApprovedSyntheticBindingIsAuthorized() {
        DebugAuthorizationRules.Decision decision =
                DebugAuthorizationRules.authorizeWithRequestHeaders(manifest, session, binding, NOW, Map.of());
        assertThat(decision.allowed()).isTrue();
        assertThat(decision.reasonCode()).isEqualTo("AUTHORIZED");
    }

    @Test
    void expiryRevocationTamperingAndLongLeaseAreRejected() {
        assertThat(DebugAuthorizationRules.authorize(manifest,
                new DebugAuthorizationRules.DebugSession("approval-1", "admin-a", NOW.minus(Duration.ofHours(3)),
                        NOW.minus(Duration.ofMinutes(1)), manifest.fingerprint(), false),
                binding, NOW).reasonCode()).isEqualTo("SESSION_EXPIRED");

        assertThat(DebugAuthorizationRules.authorize(manifest,
                new DebugAuthorizationRules.DebugSession("approval-1", "admin-a", NOW.minus(Duration.ofHours(1)),
                        NOW.plus(Duration.ofHours(1)), manifest.fingerprint(), true),
                binding, NOW).reasonCode()).isEqualTo("SESSION_REVOKED");

        assertThat(DebugAuthorizationRules.authorize(manifest,
                new DebugAuthorizationRules.DebugSession("approval-1", "admin-a", NOW.minus(Duration.ofHours(1)),
                        NOW.plus(Duration.ofHours(1)), "c".repeat(64), false),
                binding, NOW).reasonCode()).isEqualTo("MANIFEST_TAMPERED");

        assertThatThrownBy(() -> new DebugAuthorizationRules.DebugSession("approval-1", "admin-a",
                NOW, NOW.plus(Duration.ofHours(25)), manifest.fingerprint(), false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void versionDigestHoldoutOnlineAndForgedHeaderNeverUpgradeCollection() {
        assertThat(DebugAuthorizationRules.authorize(manifest, session,
                new DebugAuthorizationRules.SampleBinding("dataset-v4", "sample-17",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                        "baseline-v1", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                        "space-1", "V1", "DEVELOPMENT", true, false), NOW).reasonCode())
                .isEqualTo("BINDING_MISMATCH");

        assertThat(DebugAuthorizationRules.authorize(manifest, session,
                new DebugAuthorizationRules.SampleBinding("dataset-v3", "sample-17",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                        "baseline-v1", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                        "space-1", "V1", "HOLDOUT", true, false), NOW).reasonCode())
                .isEqualTo("RESERVED_SPLIT");

        assertThat(DebugAuthorizationRules.authorize(manifest, session,
                new DebugAuthorizationRules.SampleBinding("dataset-v3", "sample-17",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                        "baseline-v1", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                        "space-1", "V1", "DEVELOPMENT", true, true), NOW).reasonCode())
                .isEqualTo("ONLINE_CONTEXT");

        assertThat(DebugAuthorizationRules.authorizeWithRequestHeaders(manifest, session, binding, NOW,
                Map.of("X-Commerce-Debug-Body", "true")).reasonCode()).isEqualTo("FORGED_HEADER");
    }

    @Test
    void approvedBodyProjectsAllowedFieldsAndRejectsPermanentForbiddenContent() {
        DebugAuthorizationRules.Decision allowed =
                DebugAuthorizationRules.authorize(manifest, session, binding, NOW);
        Map<String, String> context = Map.of("knowledgeSpaceId", "space-1", "releaseVersion", "V1");
        SyntheticBodyProjection.Projection projected = SyntheticBodyProjection.project(allowed, manifest,
                Map.of("QUESTION", "合成问题", "FINAL_ANSWER", "合成答案",
                        "REVIEWED_CONTEXT", "已审核知识上下文"), context);

        assertThat(projected.status()).isEqualTo("PROJECTED");
        assertThat(projected.fields()).containsKeys("QUESTION", "FINAL_ANSWER", "REVIEWED_CONTEXT");
        assertThat(projected.hasBody()).isTrue();

        for (String forbidden : new String[]{"referenceAnswer", "referenceSql", "failedCandidate",
                "toolArguments", "internalReasoning", "password", "claims", "pii"}) {
            SyntheticBodyProjection.Projection rejected = SyntheticBodyProjection.project(allowed, manifest,
                    Map.of("FINAL_ANSWER", "合成答案", forbidden, "forbidden " + SECRET), context);
            assertThat(rejected.status()).as(forbidden)
                    .isIn("PROHIBITED_FIELD", "SECRET_LIKE_VALUE");
            assertThat(rejected.hasBody()).isFalse();
            assertThat(rejected.fields().toString()).doesNotContain(SECRET);
        }
        SyntheticBodyProjection.Projection unapproved = SyntheticBodyProjection.project(
                DebugAuthorizationRules.Decision.deny("SESSION_EXPIRED"), manifest,
                Map.of("QUESTION", "合成问题"), context);
        assertThat(unapproved.status()).isEqualTo("METADATA_ONLY");
        assertThat(unapproved.hasBody()).isFalse();
    }

    @Test
    void oversizedFieldsAreOmittedWithFlagsAndUnreviewedContextCancelsBody() {
        DebugAuthorizationRules.Decision allowed =
                DebugAuthorizationRules.authorize(manifest, session, binding, NOW);
        Map<String, String> context = Map.of("knowledgeSpaceId", "space-1", "releaseVersion", "V1");

        SyntheticBodyProjection.Projection oversized = SyntheticBodyProjection.project(allowed, manifest,
                Map.of("QUESTION", "x".repeat(SyntheticBodyProjection.MAX_FIELD_BYTES + 1),
                        "FINAL_ANSWER", "合成答案"), context);
        assertThat(oversized.status()).isEqualTo("PROJECTED");
        assertThat(oversized.fields()).containsOnlyKeys("FINAL_ANSWER");
        assertThat(oversized.omittedFlags()).contains("FIELD_OMITTED:QUESTION");

        SyntheticBodyProjection.Projection online = SyntheticBodyProjection.project(allowed, manifest,
                Map.of("QUESTION", "合成问题"), Map.of("online", "true",
                        "knowledgeSpaceId", "space-1", "releaseVersion", "V1"));
        assertThat(online.status()).isEqualTo("UNREVIEWED_CONTEXT");
        assertThat(online.hasBody()).isFalse();
    }
}
