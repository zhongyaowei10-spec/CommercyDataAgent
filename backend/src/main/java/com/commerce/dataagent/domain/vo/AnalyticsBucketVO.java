package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

/** 经营指标的分组结果，分组键与展示名称分别返回。 */
@Getter
@Setter
public class AnalyticsBucketVO {
    private String key;
    private String label;
    private BigDecimal value;
}
