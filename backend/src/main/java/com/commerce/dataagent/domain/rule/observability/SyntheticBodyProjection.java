package com.commerce.dataagent.domain.rule.observability;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 仅用于已授权审核合成样本的安全正文投影，永不进入普通日志或元数据项目。
 *
 * <p>字段 16KiB、快照 64KiB 上限；超限省略并标记，不截断后声称完整。
 * 命中凭据、参考答案/参考 SQL、保留集、失败候选、原始 Tool 参数或模型内部推理时整份取消。
 */
public final class SyntheticBodyProjection {

    public static final int MAX_FIELD_BYTES = 16384;
    public static final int MAX_SNAPSHOT_BYTES = 65536;

    private static final Set<String> ALWAYS_FORBIDDEN_KEYS = Set.of(
            "password", "token", "apiKey", "secret", "credential", "authorization",
            "referenceAnswer", "referenceSql", "answerKey", "holdoutLabel", "reservedTag",
            "failedCandidate", "previousCandidate", "candidateHash", "toolArguments",
            "toolRawParameters", "internalReasoning", "reasoning", "claims", "pii",
            "email", "phone", "idCard", "onlineContext");

    private static final Pattern SECRET_LIKE = Pattern.compile(
            "(?i)(sk-[a-z0-9]{8,}|pk-lf-[a-z0-9]{8,}|bearer\\s+[a-z0-9._-]{8,}|"
                    + "password\\s*=|api[_-]?key\\s*=|secret\\s*=)");

    public record Projection(Map<String, String> fields, Set<String> omittedFlags, String status) {
        public boolean hasBody() {
            return !fields.isEmpty();
        }
    }

    private SyntheticBodyProjection() {
    }

    public static Projection project(DebugAuthorizationRules.Decision decision,
            DebugAuthorizationRules.ReviewManifest manifest,
            Map<String, String> candidateBody, Map<String, String> contextMetadata) {
        if (decision == null || !decision.allowed() || manifest == null) {
            return new Projection(Map.of(), Set.of(), "METADATA_ONLY");
        }
        if (candidateBody == null || candidateBody.isEmpty()) {
            return new Projection(Map.of(), Set.of(), "EMPTY");
        }
        for (String key : candidateBody.keySet()) {
            if (key == null || !manifest.approvedScope().contains(key)
                    || ALWAYS_FORBIDDEN_KEYS.contains(key.toLowerCase(Locale.ROOT))
                    || key.toLowerCase(Locale.ROOT).contains("reference")
                    || key.toLowerCase(Locale.ROOT).contains("candidate")
                    || key.toLowerCase(Locale.ROOT).contains("reasoning")) {
                return new Projection(Map.of(), Set.of(), "PROHIBITED_FIELD");
            }
        }
        if (contextMetadata != null && ("true".equalsIgnoreCase(contextMetadata.get("online"))
                || !manifest.knowledgeSpaceId().equals(contextMetadata.get("knowledgeSpaceId"))
                || !manifest.releaseVersion().equals(contextMetadata.get("releaseVersion")))) {
            return new Projection(Map.of(), Set.of(), "UNREVIEWED_CONTEXT");
        }
        Map<String, String> safe = new LinkedHashMap<>();
        Set<String> omitted = new LinkedHashSet<>();
        int total = 0;
        for (Map.Entry<String, String> entry : candidateBody.entrySet()) {
            String value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (SECRET_LIKE.matcher(value).find()) {
                return new Projection(Map.of(), Set.of(), "SECRET_LIKE_VALUE");
            }
            int bytes = value.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > MAX_FIELD_BYTES) {
                omitted.add("FIELD_OMITTED:" + entry.getKey());
                continue;
            }
            if (total + bytes > MAX_SNAPSHOT_BYTES) {
                omitted.add("SNAPSHOT_LIMIT:" + entry.getKey());
                continue;
            }
            safe.put(entry.getKey(), value);
            total += bytes;
        }
        return new Projection(Map.copyOf(safe), Set.copyOf(omitted), "PROJECTED");
    }
}
