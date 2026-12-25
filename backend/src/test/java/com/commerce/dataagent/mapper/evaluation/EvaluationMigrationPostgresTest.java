package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.*;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** PG增量初始化保持业务数据，并以MyBatis验证评测实体、唯一键与跨对象外键。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_EVAL_IT", matches = "true")
class EvaluationMigrationPostgresTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void upgradeKeepsCommerceAndRoundTripsScopedEvaluationRecords() throws Exception {
        String database="commerce_eval_roundtrip_"+UUID.randomUUID().toString().replace("-","").substring(0,16);
        com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.create(database);
        String url=com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.BASE+database;
        Configuration config=new Configuration(new Environment("pg-eval-records",new JdbcTransactionFactory(),
                new UnpooledDataSource("org.postgresql.Driver",url,"commerce_app","app-test")));
        for(Class<?> mapper:new Class<?>[]{EvaluationFixtureMapper.class,EvaluationDatasetMapper.class,
                EvaluationDatasetVersionMapper.class,EvaluationCaseMapper.class,EvaluationRunMapper.class,
                EvaluationRunSampleMapper.class,EvaluationAttemptMapper.class,EvaluationRetrievalRecordMapper.class,EvaluationScoreMapper.class}) { config.addMapper(mapper); }
        SqlSessionFactory factory=new SqlSessionFactoryBuilder().build(config);
        int accounts;int orders;
        try(SqlSession session=factory.openSession(true)) {
            EvaluationFixtureMapper fixture=session.getMapper(EvaluationFixtureMapper.class);accounts=fixture.accountCount();orders=fixture.orderCount();
            assertEquals(10,fixture.evaluationTableCount());
        }
        // 与评测隔离库一致，只扫描结构迁移，不加载 demo 专用 seed（避免 V015 版本号冲突）。
        Flyway flyway=Flyway.configure().dataSource(url,"commerce_migrator","migration-test").defaultSchema("commerce").createSchemas(false)
                .locations("classpath:db/migration/postgresql").load();
        flyway.validate();assertEquals(0,flyway.migrate().migrationsExecuted);
        try(SqlSession session=factory.openSession(true)) {
            EvaluationFixtureMapper fixture=session.getMapper(EvaluationFixtureMapper.class);
            assertEquals(accounts,fixture.accountCount());assertEquals(orders,fixture.orderCount());
            assertEquals(10,fixture.evaluationTableCount());roundTrip(session,fixture);
        }
    }

    private void roundTrip(SqlSession session, EvaluationFixtureMapper fixture) {
        EvaluationDatasetMapper datasets = session.getMapper(EvaluationDatasetMapper.class);
        EvaluationDataset dataset = new EvaluationDataset();
        dataset.setName("经营评测"); dataset.setCreatedBy("admin");
        assertEquals(1, datasets.insert(dataset));
        assertEquals("经营评测", datasets.findById(dataset.getId()).getName());
        assertNotNull(datasets.findById(dataset.getId()).getCreatedAt());

        EvaluationDatasetVersionMapper versions = session.getMapper(EvaluationDatasetVersionMapper.class);
        EvaluationDatasetVersion version = new EvaluationDatasetVersion();
        version.setDatasetId(dataset.getId()); version.setVersionNo(1); version.setStatus("PUBLISHED");
        version.setRuleVersion("V1"); version.setContentHash("a".repeat(64)); version.setChangeReason("旧标准");
        version.setReviewedBy("admin"); version.setReviewedAt(Instant.parse("2026-12-17T00:00:00Z"));
        versions.insert(version);
        assertEquals(version.getReviewedAt(), versions.findById(version.getId()).getReviewedAt());
        assertThrows(RuntimeException.class, () -> versions.insert(version));
        version.setVersionNo(2); version.setSourceVersionId(version.getId()); version.setRuleVersion("V2");
        versions.insert(version);
        long newVersionId = version.getId();
        assertEquals("V1", versions.findById(version.getSourceVersionId()).getRuleVersion());
        EvaluationDataset other = new EvaluationDataset();
        other.setName("另一套标准"); other.setCreatedBy("admin");
        datasets.insert(other);
        version.setDatasetId(other.getId());
        assertThrows(RuntimeException.class, () -> versions.insert(version));
        version.setDatasetId(dataset.getId());
        assertEquals("V2", versions.findById(newVersionId).getRuleVersion());

        EvaluationCaseMapper cases = session.getMapper(EvaluationCaseMapper.class);
        EvaluationCase sample = new EvaluationCase();
        sample.setDatasetVersionId(newVersionId); sample.setCaseKey("paid-1"); sample.setQuestion("实付多少？");
        sample.setExpectedBehavior("QUERY"); sample.setSplit("DEVELOPMENT"); sample.setDefinitionJson("{\"unit\":\"CNY\"}");
        cases.insert(sample);
        assertEquals(json.readTree(sample.getDefinitionJson()), json.readTree(cases.findById(sample.getId()).getDefinitionJson()));
        assertThrows(RuntimeException.class, () -> cases.insert(sample));

        EvaluationRunMapper runs = session.getMapper(EvaluationRunMapper.class);
        EvaluationRun run = new EvaluationRun();
        run.setDatasetVersionId(newVersionId); run.setMode("FULL_AGENT"); run.setStatus("QUEUED");
        run.setQualityStatus("INCOMPLETE"); run.setBaselineId("golden-v1"); run.setBaselineHash("b".repeat(64));
        run.setAsOf(Instant.parse("2026-12-17T00:00:00Z")); run.setConfigJson("{}"); run.setRequestedBy("admin");
        runs.insert(run);
        assertEquals(run.getAsOf(), runs.findById(run.getId()).getAsOf());
        assertNull(runs.findById(run.getId()).getClaimToken());

        EvaluationRunSampleMapper samples = session.getMapper(EvaluationRunSampleMapper.class);
        EvaluationRunSample runSample = new EvaluationRunSample();
        runSample.setRunId(run.getId()); runSample.setDatasetVersionId(newVersionId);
        runSample.setCaseId(sample.getId()); runSample.setStatus("PENDING");
        samples.insert(runSample);
        assertEquals(sample.getId(), samples.findById(runSample.getId()).getCaseId());
        assertThrows(RuntimeException.class, () -> samples.insert(runSample));

        EvaluationAttemptMapper attempts = session.getMapper(EvaluationAttemptMapper.class);
        EvaluationAttempt attempt = new EvaluationAttempt();
        attempt.setRunId(run.getId()); attempt.setSampleId(runSample.getId()); attempt.setKind("SCORING");
        attempt.setAttemptNo(1); attempt.setStatus("RUNNING"); attempt.setSnapshotJson("{}");
        attempts.insert(attempt);
        assertEquals("SCORING", attempts.findById(attempt.getId()).getKind());
        assertThrows(RuntimeException.class, () -> attempts.insert(attempt));

        EvaluationRetrievalRecordMapper retrievals = session.getMapper(EvaluationRetrievalRecordMapper.class);
        EvaluationRetrievalRecord retrieval = new EvaluationRetrievalRecord();
        retrieval.setRunId(run.getId()); retrieval.setSampleId(runSample.getId()); retrieval.setAttemptId(attempt.getId());
        retrieval.setSequenceNo(1); retrieval.setPhase("INITIAL"); retrieval.setSource("VECTOR");
        retrieval.setRequestedK(5); retrieval.setEvidenceJson("{\"ids\":[\"A\",\"B\"]}");
        retrievals.insert(retrieval);
        assertEquals(Integer.valueOf(5), retrievals.findById(retrieval.getId()).getRequestedK());
        assertEquals(json.readTree(retrieval.getEvidenceJson()), json.readTree(retrievals.findById(retrieval.getId()).getEvidenceJson()));

        EvaluationScoreMapper scores = session.getMapper(EvaluationScoreMapper.class);
        EvaluationScore score = new EvaluationScore();
        score.setRunId(run.getId()); score.setSampleId(runSample.getId()); score.setAttemptId(attempt.getId());
        score.setMetricId("faithfulness"); score.setMetricVersion("1"); score.setStatus("SUCCESS");
        score.setScore(new BigDecimal("0.75")); score.setReason("SCORED"); score.setDetailsJson("{}");
        scores.insert(score);
        assertEquals(0, new BigDecimal("0.75").compareTo(scores.findById(score.getId()).getScore()));
        assertThrows(RuntimeException.class, () -> scores.insert(score));

        score.setMetricId("recall"); score.setScore(new BigDecimal("1.1"));
        assertThrows(RuntimeException.class, () -> scores.insert(score));
        score.setStatus("ERROR"); score.setScore(BigDecimal.ZERO);
        assertThrows(RuntimeException.class, () -> scores.insert(score));
        score.setScore(null); score.setReason("JUDGE_TIMEOUT");
        scores.insert(score);
        assertNull(scores.findById(score.getId()).getScore());

        assertThrows(RuntimeException.class, () -> fixture.deleteDataset(dataset.getId()));
        assertThrows(RuntimeException.class, () -> fixture.deleteVersion(newVersionId));
        assertThrows(RuntimeException.class, () -> fixture.deleteAttempt(attempt.getId()));

        // 外键必须同时约束所属版本、任务与样本，不能只检查各个 ID 独立存在。
        EvaluationRun foreignRun = new EvaluationRun();
        foreignRun.setDatasetVersionId(newVersionId); foreignRun.setMode("RETRIEVAL_ONLY"); foreignRun.setStatus("QUEUED");
        foreignRun.setQualityStatus("INCOMPLETE"); foreignRun.setBaselineId("golden-v1"); foreignRun.setBaselineHash("b".repeat(64));
        foreignRun.setAsOf(run.getAsOf()); foreignRun.setConfigJson("{}"); foreignRun.setRequestedBy("admin");
        runs.insert(foreignRun);
        score.setRunId(foreignRun.getId()); score.setMetricId("mismatch");
        assertThrows(RuntimeException.class, () -> scores.insert(score));
        retrieval.setRunId(foreignRun.getId()); retrieval.setSequenceNo(2);
        assertThrows(RuntimeException.class, () -> retrievals.insert(retrieval));
        runSample.setRunId(foreignRun.getId()); runSample.setDatasetVersionId(newVersionId + 999);
        assertThrows(RuntimeException.class, () -> samples.insert(runSample));
    }
}
