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
    /** 经营分析字段的逻辑标识，用于指标规则引用。 */
    private String id;
    /** 用于页面或口径说明的展示名称。 */
    private String label;
    /** 业务字段的逻辑类型，用于口径解释和规则校验。 */
    private String dataType;
    /** 字段或指标的业务计量单位，无法确定时为空。 */
    private String unit;
    /** 业务含义及使用约束的文字说明。 */
    private String description;
}
