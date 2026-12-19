package com.commerce.dataagent.integration.evaluation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;

/** Java 和 Worker 必须接受同一份 v1 样本，并拒绝越界载荷。 */
class EvaluationScoreProtocolTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final EvaluationScoreProtocol protocol = new EvaluationScoreProtocol();

    private ObjectNode example(String name) throws Exception {
        return (ObjectNode) json.readTree(Files.readString(Path.of("../evaluation-worker/protocol/v1-examples.json"))).get(name);
    }

    @Test
    void sharesPythonExamplesAndCorrelatesIdentity() throws Exception {
        ObjectNode request = example("request");
        assertEquals(request, json.valueToTree(protocol.readRequest(request.toString())));
        for (String name : List.of("success", "na", "error")) {
            ObjectNode response = example(name);
            assertEquals(response, json.readTree(json.writeValueAsString(protocol.readResponse(response.toString()))));
            protocol.requireMatching(protocol.readRequest(request.toString()), protocol.readResponse(response.toString()));
        }
        ObjectNode changed = example("success").put("attemptId", "other");
        assertThrows(IllegalArgumentException.class,
                () -> protocol.requireMatching(protocol.readRequest(request.toString()), protocol.readResponse(changed.toString())));
    }

    @Test
    void rejectsProtocolCoercionExtraSecretsAndScores() throws Exception {
        for (String name : List.of("request", "success")) {
            for (String field : List.of("apiKey", "password", "sql")) {
                ObjectNode payload = example(name).put(field, "secret");
                assertThrows(RuntimeException.class, () -> decode(name, payload));
            }
            ObjectNode payload = example(name).put("protocolVersion", "1");
            assertThrows(RuntimeException.class, () -> decode(name, payload));
            ObjectNode unknown = example(name).put("protocolVersion", 2);
            assertThrows(RuntimeException.class, () -> decode(name, unknown));
        }
        for (double invalid : new double[]{-0.1, 1.1, Double.NaN, Double.POSITIVE_INFINITY}) {
            ObjectNode payload = example("success").put("score", invalid);
            assertThrows(RuntimeException.class, () -> protocol.readResponse(payload.toString()));
        }
        ObjectNode credential = example("success").put("score", "secret-api-key-123");
        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> protocol.readResponse(credential.toString()));
        assertFalse(failure.toString().contains("secret-api-key-123"));
        assertNull(failure.getCause());
        ObjectNode stringScore = example("success").put("score", "0.75");
        assertThrows(RuntimeException.class, () -> protocol.readResponse(stringScore.toString()));
        ObjectNode error = example("error").put("score", 0);
        assertThrows(RuntimeException.class, () -> protocol.readResponse(error.toString()));
        ObjectNode secretReason = example("error").put("reason", "password=secret");
        assertThrows(RuntimeException.class, () -> protocol.readResponse(secretReason.toString()));
    }

    @Test
    void rejectsDuplicateKeysOversizedAndNestedSecrets() throws Exception {
        assertThrows(RuntimeException.class, () -> protocol.readRequest(" ".repeat(262145)));
        assertThrows(RuntimeException.class, () -> protocol.readRequest("{\"protocolVersion\":1,\"protocolVersion\":2}"));
        ObjectNode response = example("success");
        ((ObjectNode) response.get("claims").get(0)).put("apiKey", "secret");
        assertThrows(RuntimeException.class, () -> protocol.readResponse(response.toString()));
    }

    @Test
    void rejectsFractionalVersionsAndMissingNullableFields() throws Exception {
        ObjectNode fractional = example("request").put("protocolVersion", 1.5);
        assertThrows(RuntimeException.class, () -> protocol.readRequest(fractional.toString()));
        ObjectNode missing = example("na");
        missing.remove("score");
        assertThrows(RuntimeException.class, () -> protocol.readResponse(missing.toString()));
    }

    private void decode(String name, ObjectNode payload) {
        if ("request".equals(name)) {
            protocol.readRequest(payload.toString());
        } else {
            protocol.readResponse(payload.toString());
        }
    }
}
