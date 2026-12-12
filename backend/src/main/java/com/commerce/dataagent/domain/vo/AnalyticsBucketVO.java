package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

/** 经营指标的分组结果，分组键与展示名称分别返回。 */
@Getter
@Setter
public class AnalyticsBucketVO {
    /** 分组的稳定键，用于将指标值与日期、分类或 SKU 对齐。 */
    private String key;
    /** 用于页面或口径说明的展示名称。 */
    private String label;
    /** 该分组在当前指标口径下的聚合值，单位由指标决定。 */
    private BigDecimal value;
}
