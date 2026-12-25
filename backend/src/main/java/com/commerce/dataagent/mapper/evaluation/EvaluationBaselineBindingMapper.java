package com.commerce.dataagent.mapper.evaluation;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface EvaluationBaselineBindingMapper {
    @Select("SELECT current_database()") String database();
    @Select("SELECT inet_server_addr()::text || ':' || inet_server_port()::text") String serverUuid();

    @Insert("INSERT INTO evaluation_baseline_bindings(baseline_id,manifest_hash,data_hash,source_hash,registered_by) VALUES(#{id},#{manifest},#{data},#{source},#{owner})")
    int register(@Param("id") String id,@Param("manifest") String manifest,@Param("data") String data,
                 @Param("source") String source,@Param("owner") String owner);

    @Select("SELECT baseline_id,manifest_hash,data_hash,source_hash,registered_by FROM evaluation_baseline_bindings WHERE baseline_id=#{id}")
    Map<String,Object> find(@Param("id") String id);
}
