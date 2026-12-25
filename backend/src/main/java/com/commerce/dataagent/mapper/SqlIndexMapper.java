package com.commerce.dataagent.mapper;

import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SqlIndexMapper {
    @Select("SELECT status,index_version,space_id FROM schema_release_indexes WHERE schema_version=#{schema} AND rule_version=#{rule} AND model_id=#{model} AND dimensions=#{dimensions} AND space_id=#{space}")
    Map<String,Object> index(@Param("schema") String schema,@Param("rule") String rule,@Param("model") String model,@Param("dimensions") int dimensions,@Param("space") String space);
    @Insert("INSERT INTO schema_release_indexes(schema_version,rule_version,model_id,dimensions,space_id,index_version,status) VALUES(#{schema},#{rule},#{model},#{dimensions},#{space},#{version},'FAILED') ON CONFLICT (schema_version,rule_version,model_id,dimensions,space_id) DO NOTHING")
    void register(@Param("schema") String schema,@Param("rule") String rule,@Param("model") String model,@Param("dimensions") int dimensions,@Param("space") String space,@Param("version") String version);
    @Update("UPDATE schema_release_indexes SET status='BUILDING',worker_token=#{token},lease_until=CURRENT_TIMESTAMP(6) + INTERVAL '5 minutes',error_code=NULL WHERE index_version=#{version} AND model_id=#{model} AND dimensions=#{dimensions} AND space_id=#{space} AND (status='FAILED' OR (status='BUILDING' AND lease_until<CURRENT_TIMESTAMP(6)))")
    int claim(@Param("version") String version,@Param("model") String model,@Param("dimensions") int dimensions,@Param("token") String token,@Param("space") String space);
    @Update("UPDATE schema_release_indexes SET status=#{status},error_code=#{error},completed_at=CURRENT_TIMESTAMP(6),worker_token=NULL,lease_until=NULL WHERE index_version=#{version} AND worker_token=#{token}")
    int complete(@Param("version") String version,@Param("token") String token,@Param("status") String status,@Param("error") String error);
}
