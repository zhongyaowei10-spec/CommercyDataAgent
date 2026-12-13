package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.dto.sql.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class SqlLoopPolicyTest {
    @Test
    void graphRoundTripPreservesRunAndLegacyDefaults() {
        JsonMapper json = JsonMapper.builder().build();
        AgentRunState run = json.readValue("{}", AgentRunState.class);
        assertEquals(SqlLoopState.Phase.INITIAL, run.getSqlLoopState().getPhase());
        run.setStartedNanos(87654);
        run.setSqlAsOf(Instant.parse("2026-12-13T00:00:00Z"));
        run.setSchemaVersion("S1");
        run.setReleaseVersion("V1");
        run.getSqlLoopState().setPhase(SqlLoopState.Phase.AFTER_TOOL);
        run.getSqlLoopState().setToolRoundCount(1);
        run.getSqlToolState().getRequestedKeys().add("k");
        SqlValidationFeedback feedback = new SqlValidationFeedback();
        feedback.setErrorCode("BIND_TYPE");
        run.setSqlValidationFeedback(feedback);
        AgentRunState copy = json.readValue(json.writeValueAsString(run), AgentRunState.class);
        assertEquals(87654, copy.getStartedNanos());
        assertEquals(run.getSqlAsOf(), copy.getSqlAsOf());
        assertEquals("S1", copy.getSchemaVersion());
        assertEquals("V1", copy.getReleaseVersion());
        assertEquals(SqlLoopState.Phase.AFTER_TOOL, copy.getSqlLoopState().getPhase());
        assertEquals(1, copy.getSqlLoopState().getToolRoundCount());
        assertTrue(copy.getSqlToolState().getRequestedKeys().contains("k"));
        assertEquals("BIND_TYPE", copy.getSqlValidationFeedback().getErrorCode());
    }

    @Test
    void enforcesSharedBudgetAndPhaseLimits() {
        assertEquals(5000, SqlLoopPolicy.queryBudget(0, 2));
        assertEquals(0, SqlLoopPolicy.queryBudget(39000, 2));
        assertEquals(300, SqlLoopPolicy.queryBudget(43700, 1));
        assertEquals(0, SqlLoopPolicy.queryBudget(44000, 1));
        assertEquals(0, SqlLoopPolicy.toolBudget(33000, 2));
        assertEquals(1000, SqlLoopPolicy.modelBudget(43000, 0));
        assertEquals(0, SqlLoopPolicy.modelBudget(38001, 1));
        assertEquals(1000, SqlLoopPolicy.modelBudget(33000, 2));
        assertEquals(30000, SqlLoopPolicy.modelBudget(0, 0));
        SqlLoopState loop = new SqlLoopState();
        assertTrue(SqlLoopPolicy.canGenerate(loop));
        loop.setModelCallCount(1);
        assertFalse(SqlLoopPolicy.canGenerate(loop));
        loop.setPhase(SqlLoopState.Phase.AFTER_TOOL);
        loop.setToolRoundCount(1);
        loop.setToolCallCount(2);
        assertTrue(SqlLoopPolicy.canGenerate(loop));
        loop.setToolCallCount(3);
        assertFalse(SqlLoopPolicy.canGenerate(loop));
        loop.setToolCallCount(2);
        loop.setPhase(SqlLoopState.Phase.REPAIR);
        loop.setModelCallCount(2);
        loop.setGenerationCount(1);
        loop.setRepairCount(1);
        assertTrue(SqlLoopPolicy.canGenerate(loop));
        loop.setGenerationCount(2);
        assertFalse(SqlLoopPolicy.canGenerate(loop));
        loop.setGenerationCount(1);
        loop.setModelCallCount(3);
        assertFalse(SqlLoopPolicy.canGenerate(loop));
    }
}
