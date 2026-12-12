package com.commerce.dataagent.domain.dto.sql;

import java.util.List;

/**
 * 目录中可用于连接的源表、目标表及对应关联键。
 *
 * @param sourceTable 关联关系的源视图名称。
 * @param sourceColumns 源视图的关联键列，复合键按对应顺序排列。
 * @param targetTable 关联关系的目标视图名称。
 * @param targetColumns 目标视图的关联键列，与源列逐项对应。
 * @param cardinality 从源视图到目标视图的关联基数，用于理解连接粒度。
 */
public record SqlRelation(String sourceTable, List<String> sourceColumns, String targetTable,
                          List<String> targetColumns, String cardinality) {
    public SqlRelation {
        sourceColumns=List.copyOf(sourceColumns); targetColumns=List.copyOf(targetColumns);
        if (sourceColumns.size()!=targetColumns.size() || sourceColumns.isEmpty()) { throw new IllegalArgumentException("关联键不完整。"); }
    }
}
