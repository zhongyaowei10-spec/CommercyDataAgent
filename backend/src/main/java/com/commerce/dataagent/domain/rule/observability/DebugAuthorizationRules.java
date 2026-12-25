package com.commerce.dataagent.domain.rule.observability;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

/**
 * 审核合成样本正文采集的服务器授权矩阵。
 *
 * <p>仅服务器部署的不可变 manifest 与受控管理员开启的限时 session 可授权；
 * 请求头、样本自声明与线上上下文永不升级采集范围。授权决策仅返回受控原因码。
 */
public final class DebugAuthorizationRules {

    public static final Duration MAX_SESSION_DURATION = Duration.ofHours(24);
    public static final Set<String> ALLOWED_SCOPES = Set.of(
            "QUESTION", "FINAL_ANSWER", "REVIEWED_CONTEXT", "RENDERED_PROMPT");

    private DebugAuthorizationRules() {
    }

    public record ReviewManifest(String approvalId, String reviewer, String datasetVersion,
            String sampleId, String contentDigest, String baselineId, String baselineHash,
            String knowledgeSpaceId, String releaseVersion, boolean synthetic, Set<String> approvedScope) {

        public ReviewManifest {
            if (!allValid(approvalId, reviewer, datasetVersion, sampleId, contentDigest,
                    baselineId, baselineHash, knowledgeSpaceId, releaseVersion)
                    || !synthetic || approvedScope == null || approvedScope.isEmpty()
                    || !ALLOWED_SCOPES.containsAll(approvedScope)) {
                throw new IllegalArgumentException("INVALID_REVIEW_MANIFEST");
            }
            approvedScope = Set.copyOf(approvedScope);
        }

        /** 规范化内容指纹，不含参考答案或正文；用于核对不可变清单。 */
        public String fingerprint() {
            String canonical = String.join("|", approvalId, reviewer, datasetVersion, sampleId,
                    contentDigest, baselineId, baselineHash, knowledgeSpaceId, releaseVersion,
                    String.join(",", new java.util.TreeSet<>(approvedScope)));
            return sha256(canonical.getBytes(StandardCharsets.UTF_8));
        }
    }

    public record DebugSession(String approvalId, String operator, Instant startedAt,
            Instant expiresAt, String manifestFingerprint, boolean revoked) {

        public DebugSession {
            if (!ObservationIdRules.validId(approvalId) || !ObservationIdRules.validId(operator)
                    || startedAt == null || expiresAt == null
                    || expiresAt.isBefore(startedAt) || Duration.between(startedAt, expiresAt).compareTo(MAX_SESSION_DURATION) > 0
                    || !ObservationIdRules.validId(manifestFingerprint)) {
                throw new IllegalArgumentException("INVALID_DEBUG_SESSION");
            }
        }

        public boolean activeAt(Instant now) {
            return !revoked && now != null && now.isBefore(expiresAt);
        }
    }

    public record SampleBinding(String datasetVersion, String sampleId, String contentDigest,
            String baselineId, String baselineHash, String knowledgeSpaceId, String releaseVersion,
            String split, boolean synthetic, boolean onlineContext) {
    }

    public record Decision(boolean allowed, String reasonCode) {
        public static Decision allow() {
            return new Decision(true, "AUTHORIZED");
        }

        public static Decision deny(String code) {
            return new Decision(false, ObservationIdRules.validId(code) ? code : "DENIED");
        }
    }

    public static Decision authorize(ReviewManifest manifest, DebugSession session,
            SampleBinding binding, Instant now) {
        if (manifest == null || session == null || binding == null) {
            return Decision.deny("NO_AUTHORIZATION");
        }
        if (session.revoked()) {
            return Decision.deny("SESSION_REVOKED");
        }
        if (!session.activeAt(now)) {
            return Decision.deny("SESSION_EXPIRED");
        }
        if (!manifest.approvalId().equals(session.approvalId())
                || !manifest.fingerprint().equals(session.manifestFingerprint())) {
            return Decision.deny("MANIFEST_TAMPERED");
        }
        if (binding.onlineContext() || !binding.synthetic() || !manifest.synthetic()) {
            return Decision.deny("ONLINE_CONTEXT");
        }
        if ("HOLDOUT".equals(binding.split()) || "VALIDATION".equals(binding.split())) {
            return Decision.deny("RESERVED_SPLIT");
        }
        boolean matched = manifest.datasetVersion().equals(binding.datasetVersion())
                && manifest.sampleId().equals(binding.sampleId())
                && manifest.contentDigest().equals(binding.contentDigest())
                && manifest.baselineId().equals(binding.baselineId())
                && manifest.baselineHash().equals(binding.baselineHash())
                && manifest.knowledgeSpaceId().equals(binding.knowledgeSpaceId())
                && manifest.releaseVersion().equals(binding.releaseVersion());
        return matched ? Decision.allow() : Decision.deny("BINDING_MISMATCH");
    }

    /** 请求头永远不能授权正文采集；仅服务器受控命令创建的 session 有效。 */
    public static Decision authorizeWithRequestHeaders(ReviewManifest manifest, DebugSession session,
            SampleBinding binding, Instant now, Map<String, String> headers) {
        if (headers != null && !headers.isEmpty()) {
            return Decision.deny("FORGED_HEADER");
        }
        return authorize(manifest, session, binding, now);
    }

    private static boolean allValid(String... values) {
        for (String value : values) {
            if (!ObservationIdRules.validId(value)) {
                return false;
            }
        }
        return true;
    }

    private static String sha256(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
