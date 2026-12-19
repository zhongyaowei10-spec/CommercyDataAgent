package com.commerce.dataagent.mapper.evaluation;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

/** 只在注册的隔离 MyBatis 会话中使用。 */
public interface EvaluationBaselineFactsMapper {
    @Select("SELECT DATABASE()") String database();
    @Select("SELECT @@server_uuid") String serverUuid();
    @Select("SELECT table_name AS name,view_definition AS definition FROM information_schema.views WHERE table_schema=#{schema} ORDER BY table_name LIMIT 200")
    List<Map<String,Object>> views(String schema);

    @Select("SELECT descriptor FROM evaluation_dataset_manifest WHERE singleton_id=1")
    String manifest();

    @SelectProvider(type=EvaluationSnapshotSql.class, method="select")
    List<Map<String,Object>> facts(@Param("table") String table, @Param("columns") List<String> columns);
}
