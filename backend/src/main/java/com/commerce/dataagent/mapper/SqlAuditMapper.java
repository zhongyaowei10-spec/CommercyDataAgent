package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SqlAuditMapper {
    @Insert("""
        INSERT INTO agent_sql_runs(turn_id,run_id,attempt_no,schema_version,release_version,query_contract_version,query_as_of,
          executed_at,model_id,prompt_version,normalized_sql,parameter_json,catalog_ids_json,validation_status,error_code,duration_ms,row_count,truncated)
        VALUES(#{r.turnId},#{r.runId},#{attempt},#{r.schemaVersion},#{r.releaseVersion},'PG-SQL-1',#{r.sqlAsOf},
          #{executed},#{model},'CHAT-SQL-PG-PROMPT-3',#{sql},CAST(#{parameters,jdbcType=VARCHAR} AS jsonb),CAST(#{catalog,jdbcType=VARCHAR} AS jsonb),#{r.route},#{r.failureCode},#{r.durationMs},#{rows},#{truncated})
        """)
    void add(@Param("r") AgentRunState run,@Param("executed") java.time.Instant executed,@Param("model") String model,
        @Param("sql") String sql,@Param("parameters") String parameters,@Param("catalog") String catalog,
        @Param("rows") int rows,@Param("truncated") boolean truncated,@Param("attempt") int attempt);
}
