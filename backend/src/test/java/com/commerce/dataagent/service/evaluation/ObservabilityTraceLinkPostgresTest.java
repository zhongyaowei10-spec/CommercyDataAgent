package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.entity.AgentTurn;
import com.commerce.dataagent.domain.entity.evaluation.EvaluationAttempt;
import com.commerce.dataagent.domain.entity.evaluation.EvaluationScore;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import com.commerce.dataagent.mapper.evaluation.EvaluationAttemptMapper;
import com.commerce.dataagent.mapper.evaluation.EvaluationScoreMapper;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 PG 验证追加迁移旧 NULL 兼容、独立 trace 关联、状态计数与外部 trace 删除不级联。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_EVAL_IT", matches = "true")
class ObservabilityTraceLinkPostgresTest {

    @Test
    void traceLinksMigrateWithNullHistoryAndIndependentAttemptsSurviveExternalDelete() throws Exception {
        String database = "commerce_eval_obs_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        PgEvaluationTestSupport.create(database);
        String url = PgEvaluationTestSupport.BASE + database;
        // PgEvaluationTestSupport.create 已按 Flyway 顺序迁移至 V018。
        try (Connection setup = DriverManager.getConnection(url, "commerce_migrator", "migration-test");
             java.sql.Statement statement = setup.createStatement()) {
            statement.execute("INSERT INTO commerce.agent_conversations (id, owner_id, initial_json, confirmed_json, pending_json, mode) "
                    + "VALUES (1, 1, '{}', '{}', '[]', 'METRIC')");
            statement.execute("INSERT INTO evaluation.evaluation_datasets (id, name, created_by) VALUES (1, 'obs', 'admin')");
            statement.execute("INSERT INTO evaluation.evaluation_dataset_versions "
                    + "(id, dataset_id, version_no, status, rule_version, content_hash, change_reason, reviewed_by, reviewed_at) "
                    + "VALUES (1, 1, 1, 'PUBLISHED', 'V1', repeat('a', 64), 'obs', 'admin', CURRENT_TIMESTAMP)");
            statement.execute("INSERT INTO evaluation.evaluation_cases "
                    + "(id, dataset_version_id, case_key, question, expected_behavior, split, definition_json) "
                    + "VALUES (1, 1, 'c1', '旧问题', 'ANSWER', 'DEVELOPMENT', '{}')");
            statement.execute("INSERT INTO evaluation.evaluation_runs "
                    + "(id, dataset_version_id, mode, status, quality_status, baseline_id, baseline_hash, as_of, config_json, requested_by) "
                    + "VALUES (1, 1, 'FULL_AGENT', 'RUNNING', 'INCOMPLETE', 'base', repeat('b', 64), "
                    + "TIMESTAMPTZ '2026-12-24 00:00:00+00', '{}', 'admin')");
            statement.execute("INSERT INTO evaluation.evaluation_run_samples "
                    + "(id, run_id, dataset_version_id, case_id, status) VALUES (1, 1, 1, 1, 'PENDING')");
            statement.execute("INSERT INTO evaluation.evaluation_attempts "
                    + "(id, run_id, sample_id, kind, attempt_no, status, snapshot_json) "
                    + "VALUES (1, 1, 1, 'EXECUTION', 1, 'PENDING', '{}'), (2, 1, 1, 'SCORING', 1, 'PENDING', '{}')");
        }

        Configuration config = new Configuration(new Environment("obs-links", new JdbcTransactionFactory(),
                new UnpooledDataSource("org.postgresql.Driver", url, "commerce_app", "app-test")));
        config.addMapper(AgentConversationMapper.class);
        config.addMapper(EvaluationAttemptMapper.class);
        config.addMapper(EvaluationScoreMapper.class);
        try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession(true)) {
            AgentConversationMapper conversations = session.getMapper(AgentConversationMapper.class);
            EvaluationAttemptMapper attempts = session.getMapper(EvaluationAttemptMapper.class);
            EvaluationScoreMapper scores = session.getMapper(EvaluationScoreMapper.class);

            // 历史行不提供 trace_id，仍按原语义可读且为 NULL。
            AgentTurn legacy = new AgentTurn();
            legacy.setConversationId(1L);
            legacy.setRunId("legacy-" + UUID.randomUUID().toString().substring(0, 24));
            legacy.setQuestion("旧历史问题");
            legacy.setStatus("QUERY");
            legacy.setDurationMs(0);
            legacy.setSnapshotJson("{}");
            conversations.insertTurn(legacy);
            assertNull(conversations.turns(1L).getFirst().getTraceId());
            assertNull(attempts.findById(1L).getTraceId());

            String executionTrace;
            try (ObservationContext.ObservationScope ignored = ObservationContext.openRoot(Map.of(
                    "evaluationRunId", "1", "sampleId", "1", "attemptId", "1"))) {
                executionTrace = ObservationContext.currentTraceId();
                assertNotNull(executionTrace);
                assertEquals(1, attempts.claim(1L, 1L, 1L));
                attempts.setTraceId(1L, executionTrace);
                assertEquals(1, attempts.finish(1L, "COMPLETED", "{}", null));
                AgentTurn linked = new AgentTurn();
                linked.setConversationId(1L);
                linked.setRunId("linked-" + UUID.randomUUID().toString().substring(0, 24));
                linked.setQuestion("新问题");
                linked.setStatus("QUERY");
                linked.setDurationMs(1);
                linked.setSnapshotJson("{}");
                linked.setTraceId(executionTrace);
                conversations.insertTurn(linked);
            }
            assertNull(ObservationContext.currentTraceId());

            String scoringTrace;
            try (ObservationContext.ObservationScope ignored = ObservationContext.openRoot(Map.of(
                    "evaluationRunId", "1", "sampleId", "1", "attemptId", "2", "sourceAttemptId", "1"))) {
                scoringTrace = ObservationContext.currentTraceId();
                assertNotNull(scoringTrace);
                assertNotEquals(executionTrace, scoringTrace);
                assertEquals(1, attempts.start(2L, 1L, 1L, "SCORING"));
                attempts.setTraceId(2L, scoringTrace);
                EvaluationScore score = new EvaluationScore();
                score.setRunId(1L);
                score.setSampleId(1L);
                score.setAttemptId(2L);
                score.setMetricId("faithfulness");
                score.setMetricVersion("1");
                score.setStatus("SUCCESS");
                score.setScore(new java.math.BigDecimal("0.75"));
                score.setReason("SCORED");
                score.setDetailsJson("{}");
                assertEquals(1, scores.insertOnce(score));
                assertEquals(1, attempts.finish(2L, "COMPLETED", "{}", null));
            }
            assertEquals(executionTrace, attempts.findById(1L).getTraceId());
            assertEquals(scoringTrace, attempts.findById(2L).getTraceId());
            assertEquals("COMPLETED", attempts.findById(1L).getStatus());
            assertEquals("COMPLETED", attempts.findById(2L).getStatus());
            assertEquals(1, scores.forAttempt(2L).size());
            assertEquals(2, conversations.turns(1L).size());

            // 外部 trace 删除不级联删除正式 PG 问答、尝试与评分证据。
            try (Connection connection = DriverManager.getConnection(url, "commerce_migrator", "migration-test");
                 java.sql.Statement statement = connection.createStatement()) {
                assertEquals(1, statement.executeUpdate(
                        "UPDATE commerce.agent_turns SET trace_id = NULL WHERE trace_id = '" + executionTrace + "'"));
                assertEquals(2, statement.executeUpdate(
                        "UPDATE evaluation.evaluation_attempts SET trace_id = NULL WHERE trace_id IN ('"
                                + executionTrace + "', '" + scoringTrace + "')"));
            }
            assertEquals(2, conversations.turns(1L).size());
            assertEquals(1, scores.forAttempt(2L).size());
        }
    }

}
