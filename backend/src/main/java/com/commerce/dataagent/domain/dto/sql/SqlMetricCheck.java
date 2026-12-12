package com.commerce.dataagent.domain.dto.sql;

import java.time.Instant;
import lombok.Data;

@Data
public class SqlMetricCheck {
    /** 被声明为已发布指标的输出列名或别名。 */
    private String column;
    /** 指标标识，关联当前规则版本中的指标定义。 */
    private String metric;
    /** 该指标统计范围的 UTC 起点，包含。 */
    private Instant start;
    /** 该指标统计范围的 UTC 终点，不包含。 */
    private Instant end;
    /** SKU 规格标识；查询条件中为空表示不限定规格。 */
    private Long skuId;
    /** 商品主分类标识；查询条件中为空表示不限定分类。 */
    private Long categoryId;
    /** 指标证明采用的粒度：TOTAL、CATEGORY、SKU 或 DAY。 */
    private String groupBy="TOTAL";
}
