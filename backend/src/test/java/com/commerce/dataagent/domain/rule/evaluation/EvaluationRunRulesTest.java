package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationRunRulesTest {
    @Test void rejectsChangedBaselineInvalidKAndUnfrozenIdentity() {
        EvaluationRunContext context = new EvaluationRunContext();
        context.setBaselineId("golden/core"); context.setBaselineHash("a".repeat(64));
        context.setDataHash("b".repeat(64)); context.setDatasetHash("c".repeat(64));
        context.setDatasetVersionId(1L); context.setRuleVersion("V1"); context.setSchemaVersion("S1");
        context.setKnowledgeIndexVersion("V1"); context.setEmbeddingId("embed"); context.setModelId("chat");
        context.setPromptVersion("CHAT-SQL-PROMPT-2"); context.setKnowledgeSpaceId("knowledge");
        context.setSchemaSpaceId("schema"); context.setEmbeddingDimensions(8);
        context.setTimeZone("Asia/Shanghai"); context.setAsOf(Instant.parse("2026-12-12T04:00:00Z")); context.setMode("FULL_AGENT"); context.setTopK(5);
        com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.identity(context);
        new EvaluationRunRules().validate(context);
        context.setDatabaseEngine("MYSQL");
        assertThrows(IllegalArgumentException.class, () -> new EvaluationRunRules().validate(context));
        context.setDatabaseEngine("POSTGRESQL");
        context.setTopK(0);
        assertThrows(IllegalArgumentException.class, () -> new EvaluationRunRules().validate(context));
        context.setTopK(5); context.setDataHash(null);
        assertThrows(IllegalArgumentException.class, () -> new EvaluationRunRules().validate(context));
    }

}
