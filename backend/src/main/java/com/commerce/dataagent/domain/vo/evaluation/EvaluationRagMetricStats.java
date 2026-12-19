package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import lombok.Data;

/**
 * 单项指标的宏平均及适用样本统计。
 *
 * <p>value 为适用样本的宏平均；必需知识齐全率为完全命中样本数除以适用样本数，
 * 同时给出 numerator 与 denominator。RECALL、PRECISION、MRR 的分子分母为 null。
 */
@Data
public class EvaluationRagMetricStats {
    private BigDecimal value;
    private Integer numerator;
    private Integer denominator;
    private int applicableCount;
    private int notApplicableCount;
    private int errorCount;
}
