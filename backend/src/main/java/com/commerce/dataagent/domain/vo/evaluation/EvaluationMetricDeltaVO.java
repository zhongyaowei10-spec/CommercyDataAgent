package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import lombok.Data;

/** 可比批次或样本的可自动计算分数差值（目标减基线）。 */
@Data
public class EvaluationMetricDeltaVO {
    private String key;
    private String label;
    private BigDecimal baseValue;
    private BigDecimal targetValue;
    private BigDecimal delta;
    private Integer baseApplicableCount;
    private Integer targetApplicableCount;
}
