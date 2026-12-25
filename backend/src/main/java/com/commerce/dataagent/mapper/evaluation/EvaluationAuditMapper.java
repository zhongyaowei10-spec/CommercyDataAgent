package com.commerce.dataagent.mapper.evaluation;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 只在隔离基线元数据会话读取 SQL 审计摘要，不跨库读取业务账号数据。 */
@Mapper
public interface EvaluationAuditMapper {
    @Select("""
            SELECT normalized_sql AS "normalizedSql", parameter_json AS "parameterJson",
                   validation_status AS "validationStatus", error_code AS "errorCode",
                   executed_at AS "executedAt", duration_ms AS "durationMs",
                   row_count AS "rowCount", truncated AS truncated,
                   model_id AS "modelId", prompt_version AS "promptVersion"
            FROM agent_sql_runs
            WHERE run_id=#{runId}
            ORDER BY attempt_no DESC, id DESC
            LIMIT 5
            """)
    List<Map<String, Object>> audits(@Param("runId") String runId);
}
