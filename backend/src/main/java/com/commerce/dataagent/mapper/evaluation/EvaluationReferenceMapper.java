package com.commerce.dataagent.mapper.evaluation;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.SelectProvider;

/** 参考查询专用 MyBatis 边界，仅能执行单条已校验只读 SELECT，不接收网页连接配置。 */
@Mapper
public interface EvaluationReferenceMapper {
    @SelectProvider(type = EvaluationReferenceSql.class, method = "select")
    @Options(timeout = 5, fetchSize = 1000, useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<Map<String, Object>> execute(@Param("sql") String sql, @Param("parameters") List<Object> parameters);
}
