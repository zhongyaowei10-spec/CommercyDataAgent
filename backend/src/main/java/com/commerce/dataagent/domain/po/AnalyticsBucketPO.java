package com.commerce.dataagent.domain.po;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

/** 数据库按时间、商品或品类聚合得到的指标查询投影。 */
@Getter
@Setter
public class AnalyticsBucketPO {
    /** 分组的稳定键，如日期、分类 ID 或 SKU ID。 */
    private String key;
    /** 用于页面或口径说明的展示名称。 */
    private String label;
    /** 该分组在当前指标口径下的聚合值，单位由指标决定。 */
    private BigDecimal value;
}
