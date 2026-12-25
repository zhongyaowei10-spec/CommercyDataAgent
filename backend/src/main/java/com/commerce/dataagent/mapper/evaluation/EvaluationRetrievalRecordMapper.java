package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationRetrievalRecord;
import org.apache.ibatis.annotations.*;

/** 只负责评测RetrievalRecord数据映射，审核与执行边界由后续业务服务控制。 */
@Mapper
public interface EvaluationRetrievalRecordMapper {
    @Select("SELECT id AS id, run_id AS runId, sample_id AS sampleId, attempt_id AS attemptId, sequence_no AS sequenceNo, phase AS phase, source AS source, requested_k AS requestedK, evidence_json AS evidenceJson, created_at AS createdAt FROM evaluation_retrieval_records WHERE attempt_id=#{attempt} ORDER BY sequence_no LIMIT 200")
    java.util.List<EvaluationRetrievalRecord> forAttempt(@Param("attempt") long attempt);

    @Insert("INSERT INTO evaluation_retrieval_records (run_id, sample_id, attempt_id, sequence_no, phase, source, requested_k, evidence_json) VALUES (#{runId}, #{sampleId}, #{attemptId}, #{sequenceNo}, #{phase}, #{source}, #{requestedK}, CAST(#{evidenceJson,jdbcType=VARCHAR} AS jsonb))")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationRetrievalRecord value);

    @Select("SELECT id AS id, run_id AS runId, sample_id AS sampleId, attempt_id AS attemptId, sequence_no AS sequenceNo, phase AS phase, source AS source, requested_k AS requestedK, evidence_json AS evidenceJson, created_at AS createdAt FROM evaluation_retrieval_records WHERE id = #{id}")
    EvaluationRetrievalRecord findById(@Param("id") long id);
}
