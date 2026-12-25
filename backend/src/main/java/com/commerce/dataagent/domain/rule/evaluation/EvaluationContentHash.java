package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationCaseRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** JSON 对象键规范化后计算标准摘要，避免 JSON/jsonb 键顺序变化造成伪冲突。 */
public final class EvaluationContentHash {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public String compute(String ruleVersion, String changeReason, List<EvaluationCaseRequest> samples) {
        Map<String, Object> document = new TreeMap<>();
        document.put("ruleVersion", ruleVersion);
        document.put("changeReason", changeReason);
        List<EvaluationCaseRequest> ordered = new ArrayList<>(samples);
        ordered.sort(Comparator.comparing(EvaluationCaseRequest::getCaseKey));
        document.put("cases", ordered);
        try {
            String canonical = JSON.writeValueAsString(normalize(JSON.valueToTree(document)));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    public String canonicalJson(String value) { return JSON.writeValueAsString(normalize(JSON.readTree(value))); }

    private Object normalize(JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> result = new TreeMap<>();
            for (String key : node.propertyNames()) {
                result.put(key, normalize(node.get(key)));
            }
            return result;
        }
        if (node.isArray()) {
            List<Object> result = new ArrayList<>();
            for (JsonNode value : node) {
                result.add(normalize(value));
            }
            return result;
        }
        return node;
    }
}
