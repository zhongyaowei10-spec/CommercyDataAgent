package com.commerce.dataagent.mapper.evaluation;

import com.commerce.dataagent.domain.entity.evaluation.EvaluationDataset;
import org.apache.ibatis.annotations.*;

/** 只负责评测Dataset数据映射，审核与执行边界由后续业务服务控制。 */
@Mapper
public interface EvaluationDatasetMapper {
    @Select("SELECT id, name, created_by AS createdBy, created_at AS createdAt FROM evaluation_datasets ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    java.util.List<EvaluationDataset> list(@Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT id, name, created_by AS createdBy, created_at AS createdAt FROM evaluation_datasets WHERE id=#{id} FOR UPDATE")
    EvaluationDataset lock(@Param("id") long id);

    @Insert("INSERT INTO evaluation_datasets (name, created_by) VALUES (#{name}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(EvaluationDataset value);

    @Select("SELECT id AS id, name AS name, created_by AS createdBy, created_at AS createdAt FROM evaluation_datasets WHERE id = #{id}")
    EvaluationDataset findById(@Param("id") long id);
}
