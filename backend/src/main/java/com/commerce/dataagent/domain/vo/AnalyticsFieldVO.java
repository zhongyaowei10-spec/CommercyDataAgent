package com.commerce.dataagent.domain.vo;

import lombok.Getter;
import lombok.Setter;

/** 管理员可用于配置指标的获准字段说明。 */
@Getter
@Setter
public class AnalyticsFieldVO {
    private String id;
    private String label;
    private String dataType;
    private String unit;
    private String description;
}
