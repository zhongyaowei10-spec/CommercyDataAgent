package com.commerce.dataagent.mapper;
import java.util.Map;
import org.apache.ibatis.annotations.*;
/** 仅用于独立协议验收库，不清理任何其他会话的数据。 */
@Mapper
public interface ChatSqlFixtureMapper {
    @Select("SELECT IS_NULLABLE FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='agent_turns' AND column_name='release_version'") String nullableRelease();
    @Select("SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='agent_turns' AND column_name='release_version' AND referenced_table_name='analytics_releases'") int releaseForeignKeys();
    @Select("SELECT attempt_no FROM agent_sql_runs WHERE turn_id=#{id} ORDER BY attempt_no")
    java.util.List<Integer> attempts(long id);
    @Select("SELECT COUNT(*) FROM agent_sql_runs WHERE turn_id=#{id}") int auditCount(long id);
    @Select("SELECT normalized_sql AS sqlText,parameter_json AS boundValues,executed_at AS executedAt,validation_status AS status,row_count AS rowCount FROM agent_sql_runs WHERE turn_id=#{id}") Map<String,Object> audit(long id);
    @Delete("DELETE a FROM agent_sql_runs a JOIN agent_turns t ON t.id=a.turn_id WHERE t.conversation_id=#{id}") void deleteAudits(long id);
    @Delete("DELETE FROM agent_turns WHERE conversation_id=#{id} ORDER BY id DESC") void deleteTurns(long id);
    @Delete("DELETE FROM agent_conversations WHERE id=#{id}") void deleteConversation(long id);
    @Insert("INSERT INTO analytics_releases(version) VALUES(#{version})") void release(String version);
    @Insert("INSERT INTO analytics_rules SELECT #{version},metric_id,label,event_type,time_field,value_field,aggregation,operation,left_metric,right_metric,dataset,dimensions,sku_filter,category_filter FROM analytics_rules WHERE release_version='V1'") void copyRules(String version);
    @Insert("INSERT INTO knowledge_release_entries SELECT #{version},entry_id,knowledge_type,title,body,target_id,expected_intent FROM knowledge_release_entries WHERE release_version='V1'") void copyKnowledge(String version);
}
