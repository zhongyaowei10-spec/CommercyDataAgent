package com.commerce.dataagent.domain.dto.sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 通过 SQL 策略校验后的执行载荷。
 *
 * @param sql 带占位符的 SQL 文本，业务值通过参数绑定。
 * @param parameters 按 SQL 占位符出现顺序绑定的业务参数。
 * @param schema SQL 查询使用的独立授权 schema，不能回落到业务写库。
 * @param outputs 通过校验的最外层输出列名或别名集合。
 * @param database 本轮固定的数据库身份，不能从 schema 名猜测。
 * @param dialect 校验使用的数据库方言。
 * @param queryContractVersion 校验使用的查询契约。
 */
public record ValidatedSql(String sql, List<Object> parameters, String schema, java.util.Set<String> outputs,
        String database, String dialect, String queryContractVersion) {
    public ValidatedSql(String sql,List<Object> parameters,String schema,java.util.Set<String> outputs) {
        this(sql,parameters,schema,outputs,"commerce","POSTGRESQL","PG-SQL-1");
    }
    public ValidatedSql(String sql,List<Object> parameters,String schema) { this(sql,parameters,schema,java.util.Set.of()); }
    public ValidatedSql { outputs=outputs==null ? java.util.Set.of() : java.util.Set.copyOf(outputs); parameters=Collections.unmodifiableList(new ArrayList<>(parameters)); }
}
