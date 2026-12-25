package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationCase;
import org.apache.ibatis.annotations.*;

/** 只负责评测Case数据映射，审核与执行边界由后续业务服务控制。 */
@Mapper
public interface EvaluationCaseMapper {
    @Select("SELECT id AS id, dataset_version_id AS datasetVersionId, case_key AS caseKey, question AS question, expected_behavior AS expectedBehavior, split AS split, definition_json AS definitionJson, created_at AS createdAt FROM evaluation_cases WHERE dataset_version_id=#{versionId} ORDER BY case_key LIMIT 501")
    java.util.List<EvaluationCase> list(@Param("versionId") long versionId);

    @Select("SELECT id AS id, dataset_version_id AS datasetVersionId, case_key AS caseKey, question AS question, expected_behavior AS expectedBehavior, split AS split, definition_json AS definitionJson, created_at AS createdAt FROM evaluation_cases WHERE dataset_version_id=#{versionId} AND case_key=#{caseKey}")
    EvaluationCase find(@Param("versionId") long versionId, @Param("caseKey") String caseKey);

    @Update("UPDATE evaluation_cases c SET question=#{question}, expected_behavior=#{expectedBehavior}, split=#{split}, definition_json=CAST(#{definitionJson,jdbcType=VARCHAR} AS jsonb) FROM evaluation_dataset_versions v WHERE v.id=c.dataset_version_id AND c.dataset_version_id=#{datasetVersionId} AND c.case_key=#{caseKey} AND v.status='DRAFT'")
    int updateDraft(EvaluationCase value);

    @Delete("DELETE FROM evaluation_cases c USING evaluation_dataset_versions v WHERE v.id=c.dataset_version_id AND c.dataset_version_id=#{versionId} AND c.case_key=#{caseKey} AND v.status='DRAFT'")
    int deleteCase(@Param("versionId") long versionId, @Param("caseKey") String caseKey);

    @Delete("DELETE FROM evaluation_cases c USING evaluation_dataset_versions v WHERE v.id=c.dataset_version_id AND c.dataset_version_id=#{versionId} AND v.status='DRAFT'")
    int deleteDraftCases(@Param("versionId") long versionId);

    @Insert("INSERT INTO evaluation_cases (dataset_version_id, case_key, question, expected_behavior, split, definition_json) VALUES (#{datasetVersionId}, #{caseKey}, #{question}, #{expectedBehavior}, #{split}, CAST(#{definitionJson,jdbcType=VARCHAR} AS jsonb))")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationCase value);

    @Select("SELECT id AS id, dataset_version_id AS datasetVersionId, case_key AS caseKey, question AS question, expected_behavior AS expectedBehavior, split AS split, definition_json AS definitionJson, created_at AS createdAt FROM evaluation_cases WHERE id = #{id}")
    EvaluationCase findById(@Param("id") long id);
}
