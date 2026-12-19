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

    @Update("UPDATE evaluation_cases c JOIN evaluation_dataset_versions v ON v.id=c.dataset_version_id SET c.question=#{question}, c.expected_behavior=#{expectedBehavior}, c.split=#{split}, c.definition_json=#{definitionJson} WHERE c.dataset_version_id=#{datasetVersionId} AND c.case_key=#{caseKey} AND v.status='DRAFT'")
    int updateDraft(EvaluationCase value);

    @Delete("DELETE c FROM evaluation_cases c JOIN evaluation_dataset_versions v ON v.id=c.dataset_version_id WHERE c.dataset_version_id=#{versionId} AND c.case_key=#{caseKey} AND v.status='DRAFT'")
    int deleteCase(@Param("versionId") long versionId, @Param("caseKey") String caseKey);

    @Delete("DELETE c FROM evaluation_cases c JOIN evaluation_dataset_versions v ON v.id=c.dataset_version_id WHERE c.dataset_version_id=#{versionId} AND v.status='DRAFT'")
    int deleteDraftCases(@Param("versionId") long versionId);

    @Insert("INSERT INTO evaluation_cases (dataset_version_id, case_key, question, expected_behavior, split, definition_json) VALUES (#{datasetVersionId}, #{caseKey}, #{question}, #{expectedBehavior}, #{split}, #{definitionJson})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationCase value);

    @Select("SELECT id AS id, dataset_version_id AS datasetVersionId, case_key AS caseKey, question AS question, expected_behavior AS expectedBehavior, split AS split, definition_json AS definitionJson, created_at AS createdAt FROM evaluation_cases WHERE id = #{id}")
    EvaluationCase findById(@Param("id") long id);
}
