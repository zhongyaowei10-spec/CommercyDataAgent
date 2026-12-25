package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationRun;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 只负责评测Run数据映射，状态流转通过条件更新与行锁由业务服务控制。 */
@Mapper
public interface EvaluationRunMapper {
    String COLUMNS = "id,dataset_version_id AS datasetVersionId,mode,status,quality_status AS qualityStatus,"
            + "baseline_id AS baselineId,baseline_hash AS baselineHash,as_of AS asOf,config_json AS configJson,"
            + "requested_by AS requestedBy,claim_token AS claimToken,lease_until AS leaseUntil,trace_id AS traceId,created_at AS createdAt";

    @Select("SELECT " + COLUMNS + " FROM evaluation_runs WHERE id=#{id} FOR UPDATE")
    EvaluationRun lock(@Param("id") long id);

    @Insert("INSERT INTO evaluation_runs (dataset_version_id, mode, status, quality_status, baseline_id, baseline_hash, as_of, config_json, requested_by, claim_token, lease_until, trace_id) VALUES (#{datasetVersionId}, #{mode}, #{status}, #{qualityStatus}, #{baselineId}, #{baselineHash}, #{asOf}, CAST(#{configJson,jdbcType=VARCHAR} AS jsonb), #{requestedBy}, #{claimToken}, #{leaseUntil}, #{traceId})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationRun value);

    @Select("SELECT " + COLUMNS + " FROM evaluation_runs WHERE id = #{id}")
    EvaluationRun findById(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM evaluation_runs ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<EvaluationRun> list(@Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT id FROM evaluation_runs WHERE status='QUEUED' ORDER BY id LIMIT 1")
    Long nextQueued();

    @Select("SELECT id FROM evaluation_runs WHERE status='RUNNING' ORDER BY id LIMIT 200")
    List<Long> runningIds();

    @Update("UPDATE evaluation_runs SET status='RUNNING', claim_token=#{token}, lease_until=#{leaseUntil} WHERE id=#{id} AND status='QUEUED'")
    int claim(@Param("id") long id, @Param("token") String token, @Param("leaseUntil") Instant leaseUntil);

    @Update("UPDATE evaluation_runs SET lease_until=#{leaseUntil} WHERE id=#{id} AND status='RUNNING' AND claim_token=#{token}")
    int touch(@Param("id") long id, @Param("token") String token, @Param("leaseUntil") Instant leaseUntil);

    @Update("UPDATE evaluation_runs SET status='COMPLETED', claim_token=NULL, lease_until=NULL, quality_status=#{quality} WHERE id=#{id} AND status='RUNNING' AND claim_token=#{token}")
    int complete(@Param("id") long id, @Param("token") String token, @Param("quality") String quality);

    @Update("UPDATE evaluation_runs SET status='FAILED', claim_token=NULL, lease_until=NULL, quality_status='INCOMPLETE' WHERE id=#{id} AND status='RUNNING' AND claim_token=#{token}")
    int fail(@Param("id") long id, @Param("token") String token);

    @Update("UPDATE evaluation_runs SET status='CANCELLED', claim_token=NULL, lease_until=NULL, quality_status='INCOMPLETE' WHERE id=#{id} AND status IN ('QUEUED','RUNNING')")
    int cancel(@Param("id") long id);

    @Update("UPDATE evaluation_runs SET status='INTERRUPTED', claim_token=NULL, lease_until=NULL, quality_status='INCOMPLETE' WHERE id=#{id} AND status='RUNNING'")
    int interrupt(@Param("id") long id);

    @Update("UPDATE evaluation_runs SET status='QUEUED', claim_token=NULL, lease_until=NULL, quality_status='INCOMPLETE' WHERE id=#{id} AND status IN ('FAILED','INTERRUPTED','CANCELLED','COMPLETED')")
    int requeue(@Param("id") long id);
}
