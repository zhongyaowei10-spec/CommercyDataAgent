package com.commerce.dataagent.mapper.evaluation;
import org.apache.ibatis.annotations.*;

public interface EvaluationRuntimeFixtureMapper {
    @Select("SELECT COUNT(*) FROM agent_sql_runs WHERE run_id=#{id} AND executed_at IS NOT NULL")
    int executions(String id);

    @Update("UPDATE schema_tables SET physical_schema=#{schema}")
    void schema(String schema);

    @Insert("INSERT INTO evaluation_dataset_manifest(singleton_id,descriptor) VALUES(1,#{descriptor})")
    void manifest(String descriptor);

    @Insert("INSERT INTO analytics_releases(version) VALUES(#{version})")
    void release(String version);

    @Insert("INSERT INTO analytics_rules SELECT #{version},metric_id,label,event_type,time_field,value_field,aggregation,operation,left_metric,right_metric,dataset,dimensions,sku_filter,category_filter FROM analytics_rules WHERE release_version='V1'")
    void rules(String version);

    @Insert("INSERT INTO knowledge_release_entries SELECT #{version},entry_id,knowledge_type,title,body,target_id,expected_intent FROM knowledge_release_entries WHERE release_version='V1'")
    void entries(String version);

    @Insert("INSERT INTO schema_release_bindings VALUES(#{version},'PG-S1')")
    void binding(String version);

    @Update("UPDATE analytics_active_release SET release_version=#{version} WHERE singleton_id=1")
    void active(String version);

    @Update("UPDATE evaluation_facts.order_events SET amount=#{amount} WHERE event_type='PAYMENT'")
    void amount(java.math.BigDecimal amount);
}
