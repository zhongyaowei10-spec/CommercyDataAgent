package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 结果或条件差异明细，用于逐题报告定位退步。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvaluationResultDifference {
    /** COLUMN_TYPE、UNIT、COLUMN_COUNT、VALUE、MISSING_ROW、EXTRA_ROW、ORDER、TRUNCATED、CONDITIONS 等。 */
    private String kind;
    private Integer row;
    private Integer column;
    private String expected;
    private String actual;
    /** 两数值单元格的差额（实际减标准，按审核精度舍入后），非数值为 null。 */
    private BigDecimal difference;
    private String detail;
}
