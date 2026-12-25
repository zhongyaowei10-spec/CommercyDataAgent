package com.commerce.dataagent.config;

import com.commerce.dataagent.domain.rule.observability.DebugAuthorizationRules;
import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.integration.observability.ObservabilityLogEncoder;
import com.commerce.dataagent.integration.observability.StructuredRuntimeLogger;
import com.commerce.dataagent.mapper.evaluation.DebugSessionAuditMapper;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.LoggerFactory;

/**
 * 受控管理员正文调试 session 命令入口与授权元数据审计。
 *
 * <p>不接受请求头授权；在 5.2 真实接收端保留与删除能力通过前，正文采集始终禁用。
 */
public final class DebugSessionService {

    private final DebugSessionAuditMapper audit;
    private final StructuredRuntimeLogger logger;
    private final boolean bodyExportReady;
    private final Map<String, DebugAuthorizationRules.DebugSession> sessions = new ConcurrentHashMap<>();

    public DebugSessionService(DebugSessionAuditMapper audit, boolean bodyExportReady) {
        this(audit, bodyExportReady, new StructuredRuntimeLogger(
                LoggerFactory.getLogger("com.commerce.dataagent.observability"),
                new ObservabilityLogEncoder()));
    }

    DebugSessionService(DebugSessionAuditMapper audit, boolean bodyExportReady, StructuredRuntimeLogger logger) {
        this.audit = audit;
        this.bodyExportReady = bodyExportReady;
        this.logger = logger;
    }

    public DebugAuthorizationRules.DebugSession open(DebugAuthorizationRules.ReviewManifest manifest,
            String operator, Instant startedAt, Instant expiresAt) {
        if (!ObservationIdRules.validId(operator)) {
            throw new IllegalArgumentException("INVALID_OPERATOR");
        }
        DebugAuthorizationRules.DebugSession session = new DebugAuthorizationRules.DebugSession(
                manifest.approvalId(), operator, startedAt, expiresAt, manifest.fingerprint(), false);
        sessions.put(manifest.approvalId(), session);
        audit.record(manifest.approvalId(), operator, "OPEN", startedAt, expiresAt,
                manifest.fingerprint(), "AUTHORIZED");
        logger.info("observability.debug_session_opened", "AUTHORIZED", 0,
                Map.of("approvalId", manifest.approvalId(), "operator", operator));
        return session;
    }

    public void revoke(String approvalId, String operator) {
        DebugAuthorizationRules.DebugSession current = sessions.get(approvalId);
        if (current == null || current.revoked()) {
            return;
        }
        DebugAuthorizationRules.DebugSession revoked = new DebugAuthorizationRules.DebugSession(
                current.approvalId(), operator, current.startedAt(), current.expiresAt(),
                current.manifestFingerprint(), true);
        sessions.put(approvalId, revoked);
        audit.record(approvalId, operator, "REVOKE", current.startedAt(), current.expiresAt(),
                current.manifestFingerprint(), "SESSION_REVOKED");
        logger.info("observability.debug_session_revoked", "REVOKED", 0,
                Map.of("approvalId", approvalId, "operator", operator));
    }

    public DebugAuthorizationRules.Decision authorizeBody(DebugAuthorizationRules.ReviewManifest manifest,
            DebugAuthorizationRules.SampleBinding binding, Instant now, Map<String, String> requestHeaders) {
        if (!bodyExportReady) {
            return DebugAuthorizationRules.Decision.deny("BODY_EXPORT_NOT_READY");
        }
        DebugAuthorizationRules.DebugSession session = sessions.get(manifest == null ? "" : manifest.approvalId());
        DebugAuthorizationRules.Decision decision = DebugAuthorizationRules.authorizeWithRequestHeaders(
                manifest, session, binding, now, requestHeaders);
        logger.info("observability.debug_authorization", decision.allowed() ? "AUTHORIZED" : "REJECTED", 0,
                Map.of("approvalId", manifest == null ? "NONE" : manifest.approvalId(),
                        "reasonCode", decision.reasonCode()));
        return decision;
    }
}
