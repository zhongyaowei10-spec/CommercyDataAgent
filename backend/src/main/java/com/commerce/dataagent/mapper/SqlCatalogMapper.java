package com.commerce.dataagent.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SqlCatalogMapper {
    @Select("SELECT r.version,r.query_contract_version FROM schema_release_bindings b JOIN schema_releases r ON r.version=b.schema_release_version WHERE b.release_version=#{release} AND r.status='PUBLISHED'")
    Map<String,Object> binding(String release);
    @Select("SELECT table_id,physical_schema,physical_table,description FROM schema_tables WHERE version=#{version} ORDER BY table_id LIMIT 100")
    List<Map<String,Object>> tables(String version);
    @Select("SELECT table_id,physical_column,data_type,description FROM schema_columns WHERE version=#{version} AND sensitivity='BUSINESS' ORDER BY table_id,column_id LIMIT 2000")
    List<Map<String,Object>> columns(String version);
    @Select("SELECT source_table,target_table,source_columns,target_columns,cardinality FROM schema_relations WHERE version=#{version} ORDER BY relation_id LIMIT 200")
    List<Map<String,Object>> relations(String version);
    @Select("SELECT domain_code,known_from,history_complete,provenance FROM analytics_data_coverage ORDER BY domain_code")
    List<Map<String,Object>> coverage();
    @Select("SELECT table_name AS tableName,column_name AS columnName,column_type AS columnType FROM information_schema.columns WHERE table_schema=#{schema} ORDER BY table_name,column_name LIMIT 2000")
    List<Map<String,Object>> physical(String schema);
    @Insert("INSERT INTO schema_release_bindings(release_version,schema_release_version) SELECT #{candidate},schema_release_version FROM schema_release_bindings WHERE release_version=#{current} AND NOT EXISTS(SELECT 1 FROM schema_release_bindings WHERE release_version=#{candidate})")
    int bind(@Param("candidate") String candidate,@Param("current") String current);
}
