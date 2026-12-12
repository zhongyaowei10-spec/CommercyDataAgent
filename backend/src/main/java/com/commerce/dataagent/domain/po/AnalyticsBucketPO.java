package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

/** 数据库按时间、商品或品类聚合得到的指标查询投影。 */
@Getter
@Setter
public class AnalyticsBucketPO {
    private String key;
    private String label;
    private BigDecimal value;
}
