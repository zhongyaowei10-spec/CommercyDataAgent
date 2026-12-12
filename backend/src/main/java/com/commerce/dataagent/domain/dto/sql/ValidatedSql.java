package com.commerce.dataagent.domain.dto.sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record ValidatedSql(String sql, List<Object> parameters, String schema, java.util.Set<String> outputs) {
    public ValidatedSql(String sql,List<Object> parameters,String schema) { this(sql,parameters,schema,java.util.Set.of()); }
    public ValidatedSql { outputs=outputs==null ? java.util.Set.of() : java.util.Set.copyOf(outputs); parameters=Collections.unmodifiableList(new ArrayList<>(parameters)); }
}
