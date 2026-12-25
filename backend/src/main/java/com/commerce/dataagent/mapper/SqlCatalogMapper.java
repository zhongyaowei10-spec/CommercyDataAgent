package com.commerce.dataagent.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SqlCatalogMapper {
    @Select("SELECT r.version,r.query_contract_version,r.database_name,r.dialect FROM schema_release_bindings b JOIN schema_releases r ON r.version=b.schema_release_version WHERE b.release_version=#{release} AND r.status='PUBLISHED'")
    Map<String,Object> binding(String release);
    @Select("SELECT table_id,physical_schema,physical_table,description FROM schema_tables WHERE version=#{version} ORDER BY table_id LIMIT 100")
    List<Map<String,Object>> tables(String version);
    @Select("SELECT table_id,physical_column,data_type,description FROM schema_columns WHERE version=#{version} AND sensitivity='BUSINESS' ORDER BY table_id,column_id LIMIT 2000")
    List<Map<String,Object>> columns(String version);
    @Select("SELECT source_table,target_table,source_columns,target_columns,cardinality FROM schema_relations WHERE version=#{version} ORDER BY relation_id LIMIT 200")
    List<Map<String,Object>> relations(String version);
    @Select("SELECT domain_code,known_from,history_complete,provenance FROM analytics_data_coverage ORDER BY domain_code")
    List<Map<String,Object>> coverage();
    @Select("SELECT c.relname AS \"tableName\",a.attname AS \"columnName\",pg_catalog.format_type(a.atttypid,a.atttypmod) AS \"columnType\" FROM pg_catalog.pg_attribute a JOIN pg_catalog.pg_class c ON c.oid=a.attrelid JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname=#{schema} AND c.relkind='v' AND a.attnum>0 AND NOT a.attisdropped ORDER BY c.relname,a.attnum LIMIT 2000")
    List<Map<String,Object>> physical(String schema);
    @Select("SELECT current_database()")
    String database();
    @Insert("INSERT INTO schema_release_bindings(release_version,schema_release_version) SELECT #{candidate},schema_release_version FROM schema_release_bindings WHERE release_version=#{current} AND NOT EXISTS(SELECT 1 FROM schema_release_bindings WHERE release_version=#{candidate})")
    int bind(@Param("candidate") String candidate,@Param("current") String current);
}
