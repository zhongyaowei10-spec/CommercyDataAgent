package com.commerce.dataagent.domain.dto.sql;

import java.util.List;

public record SqlRelation(String sourceTable, List<String> sourceColumns, String targetTable,
                          List<String> targetColumns, String cardinality) {
    public SqlRelation {
        sourceColumns=List.copyOf(sourceColumns); targetColumns=List.copyOf(targetColumns);
        if (sourceColumns.size()!=targetColumns.size() || sourceColumns.isEmpty()) { throw new IllegalArgumentException("关联键不完整。"); }
    }
}
