package com.commerce.dataagent.domain.dto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 不可变检索身份；仅含模型/端点摘要，不包含认证信息。 */
public record VectorSpace(String id, String backendVersion, String modelId, int dimensions,
                          String metric, String algorithm, String configDigest, String namespace, String kind) {
    public static VectorSpace create(String model, int dimensions, String namespace, String kind) {
        if (model == null || model.isBlank() || model.length() > 100 || dimensions < 1 || dimensions > 16000
                || namespace == null || !namespace.matches("[a-z0-9_]{1,80}")
                || !("BUSINESS".equals(kind) || "SCHEMA".equals(kind))) {
            throw new IllegalArgumentException("检索空间配置无效。");
        }
        String config = hash("PGVECTOR-0.8.7|COSINE|EXACT|ORDER_ENTRY_ID|SCORE=1-DISTANCE|1");
        String id = hash(model + "\n" + dimensions + "\n" + namespace + "\n" + kind + "\n" + config);
        return new VectorSpace(id, "PGVECTOR-0.8.7", model, dimensions, "COSINE", "EXACT", config, namespace, kind);
    }

    public static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
