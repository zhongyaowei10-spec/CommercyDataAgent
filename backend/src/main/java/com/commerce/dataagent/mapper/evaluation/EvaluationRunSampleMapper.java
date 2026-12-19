package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationRunSample;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 只负责评测RunSample数据映射，取消、中断与重试由业务服务统一控制。 */
@Mapper
public interface EvaluationRunSampleMapper {
    String COLUMNS = "id, run_id AS runId, dataset_version_id AS datasetVersionId, case_id AS caseId, status AS status, created_at AS createdAt";

    @Update("UPDATE evaluation_run_samples SET status=#{status} WHERE id=#{id}")
    int status(@Param("id") long id,@Param("status") String status);

    @Insert("INSERT INTO evaluation_run_samples (run_id, dataset_version_id, case_id, status) VALUES (#{runId}, #{datasetVersionId}, #{caseId}, #{status})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationRunSample value);

    @Select("SELECT " + COLUMNS + " FROM evaluation_run_samples WHERE id = #{id}")
    EvaluationRunSample findById(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM evaluation_run_samples WHERE run_id=#{runId} ORDER BY id LIMIT 1000")
    List<EvaluationRunSample> list(@Param("runId") long runId);

    @Update("UPDATE evaluation_run_samples SET status='CANCELLED' WHERE run_id=#{runId} AND status IN ('PENDING','RUNNING')")
    int cancelUnfinished(@Param("runId") long runId);

    @Update("UPDATE evaluation_run_samples SET status='INTERRUPTED' WHERE run_id=#{runId} AND status IN ('PENDING','RUNNING')")
    int interruptUnfinished(@Param("runId") long runId);

    @Update("UPDATE evaluation_run_samples SET status='CANCELLED' WHERE id=#{id} AND run_id=#{runId} AND status IN ('PENDING','RUNNING','COMPLETED')")
    int cancelActiveSample(@Param("runId") long runId, @Param("id") long id);

    @Update("UPDATE evaluation_run_samples SET status='INTERRUPTED' WHERE id=#{id} AND run_id=#{runId} AND status IN ('PENDING','RUNNING','COMPLETED')")
    int interruptActiveSample(@Param("runId") long runId, @Param("id") long id);

    @Update("UPDATE evaluation_run_samples SET status='PENDING' WHERE id=#{id} AND run_id=#{runId} AND status IN ('ERROR','CANCELLED','INTERRUPTED','PENDING')")
    int resetForRetry(@Param("runId") long runId, @Param("id") long id);
}
