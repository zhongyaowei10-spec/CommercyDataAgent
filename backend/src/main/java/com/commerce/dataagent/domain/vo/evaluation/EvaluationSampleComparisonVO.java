package com.commerce.dataagent.domain.vo.evaluation;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 逐题并排对比；不可比时仅并排展示两套样本与标准，不计算差值。 */
@Data
public class EvaluationSampleComparisonVO {
    private String caseKey;
    private String question;
    private EvaluationSampleReportVO base;
    private EvaluationSampleReportVO target;
    private List<EvaluationMetricDeltaVO> deltas = new ArrayList<>();
}
