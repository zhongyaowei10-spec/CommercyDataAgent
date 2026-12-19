package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationCaseRequest;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationDatasetRulesTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final EvaluationDatasetRules rules = new EvaluationDatasetRules();

    private EvaluationCaseRequest sample() {
        EvaluationCaseRequest request = new EvaluationCaseRequest();
        request.setCaseKey("paid-1"); request.setQuestion("实付多少？");
        request.setExpectedBehavior("QUERY"); request.setSplit("DEVELOPMENT");
        request.setDefinition(json.readTree("""
                {"mode":"FULL_AGENT","knowledgeVersion":"V1","schemaVersion":"S1",
                 "baseline":{"id":"golden-v1/core","hash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "asOf":"2026-12-12T04:00:00Z","timeZone":"Asia/Shanghai"},
                 "reference":{"sql":"SELECT SUM(amount) AS value FROM order_events","parameters":[],
                   "columns":[{"name":"value","type":"DECIMAL","unit":"CNY"}],"rows":[["1095.00"]],
                   "ordered":false,"scale":2,"roundingMode":"HALF_UP"}}
                """));
        return request;
    }

    @Test void queryNeedsStandardsButRetrievalDoesNotNeedSql() {
        EvaluationCaseRequest request = sample();
        assertTrue(rules.validate(List.of(request), "V1", true).isEmpty());
        request.setDefinition(json.readTree("{\"mode\":\"RETRIEVAL_ONLY\",\"knowledgeVersion\":\"V1\",\"relevantKnowledgeGroups\":[]}"));
        assertTrue(rules.validate(List.of(request), "V1", true).isEmpty());
        assertFalse(request.getDefinition().has("reference"));
        assertFalse(request.getDefinition().has("requiredKnowledgeGroups"));
    }

    @Test void reportsAllMissingAndInvalidFieldsWithoutExecutingSql() {
        EvaluationCaseRequest request = sample();
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition()).remove("baseline");
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition().get("reference")).remove("scale");
        List<?> errors = rules.validate(List.of(request), "V1", true);
        assertTrue(errors.size() >= 2);
        assertTrue(errors.toString().contains("baseline"));
        assertTrue(errors.toString().contains("scale"));
    }

    @Test void rejectsDuplicateIdsUnknownUnitsUnsafeSqlAndInvalidGroups() {
        assertTrue(rules.validate(List.of(sample(), sample()), "V1", false).toString().contains("DUPLICATE"));
        for (String sql : List.of("DELETE FROM orders", "SELECT password_hash FROM accounts",
                "SELECT SLEEP(2)", "SELECT id FROM orders; DELETE FROM orders", "SELECT id FROM orders WHERE id=?")) {
            EvaluationCaseRequest request = sample();
            ((tools.jackson.databind.node.ObjectNode) request.getDefinition().get("reference")).put("sql", sql);
            assertTrue(rules.validate(List.of(request), "V1", false).toString().contains("REFERENCE_SQL"), sql);
        }
        EvaluationCaseRequest request = sample();
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition().get("reference").get("columns").get(0)).put("unit", "美元");
        assertTrue(rules.validate(List.of(request), "V1", false).toString().contains("UNIT"));
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition()).set("relevantKnowledgeGroups", json.readTree("[[\"A\",\"A2\"],[\"A2\"]]"));
        assertTrue(rules.validate(List.of(request), "V1", false).toString().contains("GROUP"));
    }

    @Test void requiredEquivalentGroupCannotMergeDistinctRelevantConcepts() {
        EvaluationCaseRequest request = sample();
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition()).set("relevantKnowledgeGroups", json.readTree("[[\"A\",\"A2\"],[\"B\"]]"));
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition()).set("requiredKnowledgeGroups", json.readTree("[[\"A\",\"B\"]]"));
        assertTrue(rules.validate(List.of(request), "V1", false).toString().contains("GROUP"));
    }

    @Test void keepsUnlabelledAndApprovedEmptyDistinctAndFlagsMultiTurnImport() {
        EvaluationCaseRequest request = sample();
        assertFalse(request.getDefinition().has("relevantKnowledgeGroups"));
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition()).set("relevantKnowledgeGroups", json.readTree("[]"));
        assertTrue(rules.validate(List.of(request), "V1", true).isEmpty());
        ((tools.jackson.databind.node.ObjectNode) request.getDefinition()).set("reviewRequired", json.readTree("[\"MULTI_TURN\"]"));
        assertTrue(rules.validate(List.of(request), "V1", false).isEmpty());
        assertTrue(rules.validate(List.of(request), "V1", true).toString().contains("REVIEW_REQUIRED"));
    }
}
