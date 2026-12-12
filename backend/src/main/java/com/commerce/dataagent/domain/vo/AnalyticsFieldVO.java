package com.commerce.dataagent.domain.vo;

import lombok.Getter;
import lombok.Setter;

/** 管理员可用于配置指标的获准字段说明。 */
@Getter
@Setter
public class AnalyticsFieldVO {
    /** 对外展示的经营分析字段标识。 */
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
