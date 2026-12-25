package com.commerce.dataagent.mapper.evaluation;

import org.apache.ibatis.annotations.*;

/** 仅用于隔离迁移与约束验收。 */
public interface EvaluationFixtureMapper {
    @Select("SELECT COUNT(*) FROM accounts")
    int accountCount();

    @Select("SELECT COUNT(*) FROM orders")
    int orderCount();

    @Select("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'evaluation' AND table_name LIKE 'evaluation_%'")
    int evaluationTableCount();

    @Delete("DELETE FROM evaluation_datasets WHERE id = #{id}")
    int deleteDataset(long id);

    @Delete("DELETE FROM evaluation_dataset_versions WHERE id = #{id}")
    int deleteVersion(long id);

    @Delete("DELETE FROM evaluation_attempts WHERE id = #{id}")
    int deleteAttempt(long id);
}
