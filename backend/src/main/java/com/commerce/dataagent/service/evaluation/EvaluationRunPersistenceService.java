package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.mapper.evaluation.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 评测任务控制库短事务：行锁串行化状态流转，延迟的尝试结果不能覆盖取消或新状态。 */
@Service
public class EvaluationRunPersistenceService {
    private final EvaluationRunMapper runs;
    private final EvaluationRunSampleMapper samples;
    private final EvaluationAttemptMapper attempts;
    private final EvaluationScoreMapper scores;

    public EvaluationRunPersistenceService(EvaluationRunMapper runs, EvaluationRunSampleMapper samples,
            EvaluationAttemptMapper attempts, EvaluationScoreMapper scores) {
        this.runs = runs;
        this.samples = samples;
        this.attempts = attempts;
        this.scores = scores;
    }

    @Transactional
    public void createRun(EvaluationRun run, List<EvaluationRunSample> rows) {
        run.setTraceId(com.commerce.dataagent.integration.observability.ObservationContext.currentTraceId());
        runs.insert(run);
        for (EvaluationRunSample row : rows) {
            row.setRunId(run.getId());
            samples.insert(row);
        }
    }

    @Transactional
    public void cancel(long runId) {
        EvaluationRun run = runs.lock(runId);
        if (run == null) {
            throw EvaluationFailure.missing();
        }
        if (!"QUEUED".equals(run.getStatus()) && !"RUNNING".equals(run.getStatus())) {
            throw EvaluationFailure.conflict();
        }
        if (runs.cancel(runId) != 1) {
            throw EvaluationFailure.conflict();
        }
        List<Long> activeSamples = attempts.activeSampleIds(runId);
        samples.cancelUnfinished(runId);
        attempts.cancelUnfinished(runId);
        for (Long sampleId : activeSamples) {
            samples.cancelActiveSample(runId, sampleId);
        }
    }

    @Transactional
    public void retry(long runId) {
        EvaluationRun run = runs.lock(runId);
        if (run == null) {
            throw EvaluationFailure.missing();
        }
        if ("QUEUED".equals(run.getStatus()) || "RUNNING".equals(run.getStatus())) {
            throw EvaluationFailure.conflict();
        }
        int reset = 0;
        for (EvaluationRunSample sample : samples.list(runId)) {
            if (!"COMPLETED".equals(sample.getStatus())) {
                if (samples.resetForRetry(runId, sample.getId()) == 1) {
                    reset++;
                }
            }
        }
        if (reset == 0) {
            throw EvaluationFailure.conflict();
        }
        if (runs.requeue(runId) != 1) {
            throw EvaluationFailure.conflict();
        }
    }

    @Transactional
    public EvaluationAttempt newAttempt(long runId, long sampleId, String kind, String claimToken) {
        EvaluationRun run = runs.lock(runId);
        if (run == null) {
            throw EvaluationFailure.missing();
        }
        if (claimToken == null) {
            if ("QUEUED".equals(run.getStatus()) || "RUNNING".equals(run.getStatus())) {
                throw EvaluationFailure.conflict();
            }
        } else if (!"RUNNING".equals(run.getStatus()) || !Objects.equals(claimToken, run.getClaimToken())) {
            throw new IllegalStateException("评测任务不再由当前执行器持有。");
        }
        EvaluationAttempt attempt = new EvaluationAttempt();
        attempt.setRunId(runId);
        attempt.setSampleId(sampleId);
        attempt.setKind(kind);
        attempt.setAttemptNo(attempts.nextAttemptNo(runId, sampleId, kind));
        attempt.setStatus("PENDING");
        attempt.setSnapshotJson("{}");
        // trace 在执行/评分尝试开始时写入独立 root，不沿用创建任务的 HTTP trace。
        attempts.insert(attempt);
        return attempt;
    }

    @Transactional
    public boolean startScoringAttempt(long attemptId, long runId, long sampleId, String claimToken, boolean live) {
        EvaluationRun run = runs.lock(runId);
        if (!activeForScoring(run, claimToken, live)) {
            return false;
        }
        return attempts.start(attemptId, runId, sampleId, "SCORING") == 1;
    }

    /**
     * 幂等保存评分结果：仅当任务与尝试仍处于预期运行态且对应分数不存在时写入一次。
     * 返回 false 表示迟到、取消或重复结果，调用方不得再改写任务状态。
     */
    @Transactional
    public boolean storeScoringResult(long runId, long sampleId, long attemptId, String claimToken, boolean live,
            String status, String attemptStatus, String reason, BigDecimal score, String detailsJson, String snapshotJson) {
        EvaluationRun run = runs.lock(runId);
        if (!activeForScoring(run, claimToken, live)) {
            return false;
        }
        EvaluationAttempt attempt = attempts.findById(attemptId);
        if (attempt == null || !attempt.getRunId().equals(runId) || !attempt.getSampleId().equals(sampleId)
                || !"SCORING".equals(attempt.getKind()) || !"RUNNING".equals(attempt.getStatus())) {
            return false;
        }
        EvaluationScore row = new EvaluationScore();
        row.setRunId(runId);
        row.setSampleId(sampleId);
        row.setAttemptId(attemptId);
        row.setMetricId("faithfulness");
        row.setMetricVersion("1");
        row.setStatus(status);
        row.setScore("SUCCESS".equals(status) ? score : null);
        row.setReason(reason);
        row.setDetailsJson(detailsJson);
        int inserted = scores.insertOnce(row);
        String error = "ERROR".equals(attemptStatus) ? reason : null;
        if (inserted != 1) {
            // 并发重复响应：唯一键保证成绩仅有一次；若尝试仍在运行则收敛为本次结果。
            if (!"RUNNING".equals(attempts.findById(attemptId).getStatus())) {
                return false;
            }
        }
        String traceId = com.commerce.dataagent.integration.observability.ObservationContext.currentTraceId();
        if (traceId != null) {
            attempts.setTraceId(attemptId, traceId);
        }
        if (attempts.finish(attemptId, attemptStatus, snapshotJson, error) != 1) {
            throw new IllegalStateException("评分尝试已结束。");
        }
        return inserted == 1;
    }

    private boolean activeForScoring(EvaluationRun run, String claimToken, boolean live) {
        if (run == null) {
            return false;
        }
        if (live) {
            return "RUNNING".equals(run.getStatus()) && Objects.equals(claimToken, run.getClaimToken());
        }
        return !"QUEUED".equals(run.getStatus()) && !"RUNNING".equals(run.getStatus());
    }

    @Transactional
    public boolean touchLease(long runId, String claimToken, Instant leaseUntil) {
        return runs.touch(runId, claimToken, leaseUntil) == 1;
    }

    @Transactional
    public void completeRun(long runId, String claimToken, String qualityStatus) {
        if (runs.complete(runId, claimToken, qualityStatus) == 1) {
            return;
        }
        EvaluationRun current = runs.lock(runId);
        if (current != null && "RUNNING".equals(current.getStatus()) && !Objects.equals(claimToken, current.getClaimToken())) {
            throw new IllegalStateException("评测任务领取令牌已变化。");
        }
    }

    @Transactional
    public void failRun(long runId, String claimToken) {
        runs.fail(runId, claimToken);
    }

    @Transactional
    public boolean interruptIfStale(long runId, Instant now, String instancePrefix, boolean startup) {
        EvaluationRun run = runs.lock(runId);
        if (run == null || !"RUNNING".equals(run.getStatus())) {
            return false;
        }
        boolean expired = run.getLeaseUntil() != null && !run.getLeaseUntil().isAfter(now);
        boolean foreign = startup && (run.getClaimToken() == null || !run.getClaimToken().startsWith(instancePrefix + ":"));
        if (!expired && !foreign) {
            return false;
        }
        if (runs.interrupt(runId) != 1) {
            return false;
        }
        List<Long> activeSamples = attempts.activeSampleIds(runId);
        samples.interruptUnfinished(runId);
        attempts.interruptUnfinished(runId);
        for (Long sampleId : activeSamples) {
            samples.interruptActiveSample(runId, sampleId);
        }
        return true;
    }
}
