package com.commerce.dataagent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 经营分析获准字段的持久化实体。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AnalyticsField {
    private String id;
    private String label;
    private String dataType;
    private String unit;
    private String description;
}
