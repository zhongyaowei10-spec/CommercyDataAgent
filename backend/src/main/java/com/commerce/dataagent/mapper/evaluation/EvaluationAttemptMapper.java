package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationAttempt;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 只负责评测Attempt数据映射，执行与评分尝试通过条件更新保护状态。 */
@Mapper
public interface EvaluationAttemptMapper {
    String COLUMNS = "id, run_id AS runId, sample_id AS sampleId, kind AS kind, attempt_no AS attemptNo, status AS status, snapshot_json AS snapshotJson, error_code AS errorCode, trace_id AS traceId, created_at AS createdAt";

    @Update("UPDATE evaluation_attempts SET status='RUNNING' WHERE id=#{id} AND run_id=#{run} AND sample_id=#{sample} AND kind='EXECUTION' AND status='PENDING'")
    int claim(@Param("id") long id,@Param("run") long run,@Param("sample") long sample);

    @Update("UPDATE evaluation_attempts SET status='RUNNING' WHERE id=#{id} AND run_id=#{run} AND sample_id=#{sample} AND kind=#{kind} AND status='PENDING'")
    int start(@Param("id") long id,@Param("run") long run,@Param("sample") long sample,@Param("kind") String kind);

    @Update("UPDATE evaluation_attempts SET trace_id=#{traceId} WHERE id=#{id} AND trace_id IS NULL")
    int setTraceId(@Param("id") long id, @Param("traceId") String traceId);

    @Update("UPDATE evaluation_attempts SET status=#{status},snapshot_json=CAST(#{snapshot,jdbcType=VARCHAR} AS jsonb),error_code=#{error} WHERE id=#{id} AND status IN ('PENDING','RUNNING')")
    int finish(@Param("id") long id,@Param("status") String status,@Param("snapshot") String snapshot,@Param("error") String error);

    @Insert("INSERT INTO evaluation_attempts (run_id, sample_id, kind, attempt_no, status, snapshot_json, error_code, trace_id) VALUES (#{runId}, #{sampleId}, #{kind}, #{attemptNo}, #{status}, CAST(#{snapshotJson,jdbcType=VARCHAR} AS jsonb), #{errorCode}, #{traceId})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationAttempt value);

    @Select("SELECT " + COLUMNS + " FROM evaluation_attempts WHERE id = #{id}")
    EvaluationAttempt findById(@Param("id") long id);

    @Select("SELECT COALESCE(MAX(attempt_no),0)+1 FROM evaluation_attempts WHERE run_id=#{runId} AND sample_id=#{sampleId} AND kind=#{kind}")
    int nextAttemptNo(@Param("runId") long runId, @Param("sampleId") long sampleId, @Param("kind") String kind);

    @Select("SELECT " + COLUMNS + " FROM evaluation_attempts WHERE run_id=#{runId} AND sample_id=#{sampleId} AND kind=#{kind} ORDER BY attempt_no DESC LIMIT 1")
    EvaluationAttempt latest(@Param("runId") long runId, @Param("sampleId") long sampleId, @Param("kind") String kind);

    @Select("SELECT " + COLUMNS + " FROM evaluation_attempts WHERE run_id=#{runId} AND sample_id=#{sampleId} AND kind=#{kind} AND status='COMPLETED' ORDER BY attempt_no DESC LIMIT 1")
    EvaluationAttempt latestCompleted(@Param("runId") long runId, @Param("sampleId") long sampleId, @Param("kind") String kind);

    @Select("SELECT " + COLUMNS + " FROM evaluation_attempts WHERE run_id=#{runId} ORDER BY id LIMIT 10000")
    List<EvaluationAttempt> listForRun(@Param("runId") long runId);

    @Select("SELECT DISTINCT sample_id FROM evaluation_attempts WHERE run_id=#{runId} AND status IN ('PENDING','RUNNING')")
    List<Long> activeSampleIds(@Param("runId") long runId);

    @Update("UPDATE evaluation_attempts SET status='CANCELLED', error_code='RUN_CANCELLED' WHERE run_id=#{runId} AND status IN ('PENDING','RUNNING')")
    int cancelUnfinished(@Param("runId") long runId);

    @Update("UPDATE evaluation_attempts SET status='INTERRUPTED', error_code='SERVICE_INTERRUPTED' WHERE run_id=#{runId} AND status IN ('PENDING','RUNNING')")
    int interruptUnfinished(@Param("runId") long runId);
}
