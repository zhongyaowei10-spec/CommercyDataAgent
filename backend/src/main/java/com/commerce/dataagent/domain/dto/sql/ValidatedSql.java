package com.commerce.dataagent.domain.dto.sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record ValidatedSql(String sql, List<Object> parameters, String schema) {
    public ValidatedSql { parameters=Collections.unmodifiableList(new ArrayList<>(parameters)); }
}
