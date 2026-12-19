package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationDatasetVersion;
import org.apache.ibatis.annotations.*;

/** 只负责评测DatasetVersion数据映射，审核与执行边界由后续业务服务控制。 */
@Mapper
public interface EvaluationDatasetVersionMapper {
    @Select("SELECT id AS id, dataset_id AS datasetId, version_no AS versionNo, source_version_id AS sourceVersionId, status AS status, rule_version AS ruleVersion, content_hash AS contentHash, change_reason AS changeReason, reviewed_by AS reviewedBy, reviewed_at AS reviewedAt, created_at AS createdAt FROM evaluation_dataset_versions WHERE id=#{id} FOR UPDATE")
    EvaluationDatasetVersion lock(@Param("id") long id);

    @Select("SELECT id AS id, dataset_id AS datasetId, version_no AS versionNo, source_version_id AS sourceVersionId, status AS status, rule_version AS ruleVersion, content_hash AS contentHash, change_reason AS changeReason, reviewed_by AS reviewedBy, reviewed_at AS reviewedAt, created_at AS createdAt FROM evaluation_dataset_versions WHERE dataset_id=#{id} ORDER BY version_no DESC LIMIT 100")
    java.util.List<EvaluationDatasetVersion> list(@Param("id") long id);

    @Select("SELECT COALESCE(MAX(version_no),0)+1 FROM evaluation_dataset_versions WHERE dataset_id=#{datasetId}")
    int nextVersion(@Param("datasetId") long datasetId);

    @Update("UPDATE evaluation_dataset_versions SET content_hash=#{hash} WHERE id=#{id} AND status='DRAFT' AND content_hash=#{expectedHash}")
    int updateHash(@Param("id") long id, @Param("expectedHash") String expectedHash, @Param("hash") String hash);

    @Update("UPDATE evaluation_dataset_versions SET status='PUBLISHED', reviewed_by=#{reviewer}, reviewed_at=#{reviewedAt} WHERE id=#{id} AND status='DRAFT' AND content_hash=#{expectedHash}")
    int publish(@Param("id") long id, @Param("expectedHash") String expectedHash,
                @Param("reviewer") String reviewer, @Param("reviewedAt") java.time.Instant reviewedAt);

    @Delete("DELETE FROM evaluation_dataset_versions WHERE id=#{id} AND status='DRAFT' AND content_hash=#{expectedHash}")
    int deleteDraft(@Param("id") long id, @Param("expectedHash") String expectedHash);

    @Insert("INSERT INTO evaluation_dataset_versions (dataset_id, version_no, source_version_id, status, rule_version, content_hash, change_reason, reviewed_by, reviewed_at) VALUES (#{datasetId}, #{versionNo}, #{sourceVersionId}, #{status}, #{ruleVersion}, #{contentHash}, #{changeReason}, #{reviewedBy}, #{reviewedAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationDatasetVersion value);

    @Select("SELECT id AS id, dataset_id AS datasetId, version_no AS versionNo, source_version_id AS sourceVersionId, status AS status, rule_version AS ruleVersion, content_hash AS contentHash, change_reason AS changeReason, reviewed_by AS reviewedBy, reviewed_at AS reviewedAt, created_at AS createdAt FROM evaluation_dataset_versions WHERE id = #{id}")
    EvaluationDatasetVersion findById(@Param("id") long id);
}
