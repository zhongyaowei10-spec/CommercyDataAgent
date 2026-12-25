package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationScore;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

/** 只负责评测Score数据映射，尝试唯一键保证重复响应仅记录一次。 */
@Mapper
public interface EvaluationScoreMapper {
    String COLUMNS = "id AS id, run_id AS runId, sample_id AS sampleId, attempt_id AS attemptId, metric_id AS metricId, metric_version AS metricVersion, status AS status, score AS score, reason AS reason, details_json AS detailsJson, created_at AS createdAt";

    @Insert("INSERT INTO evaluation_scores (run_id, sample_id, attempt_id, metric_id, metric_version, status, score, reason, details_json) VALUES (#{runId}, #{sampleId}, #{attemptId}, #{metricId}, #{metricVersion}, #{status}, #{score}, #{reason}, CAST(#{detailsJson,jdbcType=VARCHAR} AS jsonb))")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationScore value);

    @Insert("INSERT INTO evaluation_scores (run_id, sample_id, attempt_id, metric_id, metric_version, status, score, reason, details_json) VALUES (#{runId}, #{sampleId}, #{attemptId}, #{metricId}, #{metricVersion}, #{status}, #{score}, #{reason}, CAST(#{detailsJson,jdbcType=VARCHAR} AS jsonb)) ON CONFLICT ON CONSTRAINT uq_eval_score DO NOTHING")
    int insertOnce(EvaluationScore value);

    @Select("SELECT " + COLUMNS + " FROM evaluation_scores WHERE id = #{id}")
    EvaluationScore findById(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM evaluation_scores WHERE attempt_id=#{attempt} ORDER BY id LIMIT 20")
    List<EvaluationScore> forAttempt(@Param("attempt") long attempt);

    @Select("SELECT " + COLUMNS + " FROM evaluation_scores WHERE run_id=#{runId} ORDER BY id LIMIT 10000")
    List<EvaluationScore> forRun(@Param("runId") long runId);

    @Select("""
            SELECT a.sample_id AS sampleId, s.status AS status
            FROM evaluation_attempts a
            LEFT JOIN evaluation_scores s ON s.attempt_id = a.id AND s.run_id = a.run_id
            WHERE a.run_id = #{runId} AND a.kind = 'SCORING'
              AND a.attempt_no = (
                SELECT MAX(b.attempt_no) FROM evaluation_attempts b
                WHERE b.run_id = a.run_id AND b.sample_id = a.sample_id AND b.kind = 'SCORING')
            """)
    List<Map<String, Object>> latestStatuses(@Param("runId") long runId);
}
