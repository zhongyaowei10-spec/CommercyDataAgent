package com.commerce.dataagent.domain.vo.evaluation;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 批次比较：仅同口径可比批次计算成绩差值与逐题差值，其他批次只并排展示。 */
@Data
public class EvaluationReportComparisonVO {
    private EvaluationReportVO base;
    private EvaluationReportVO target;
    private boolean comparable;
    private List<String> incompatibilityReasons = new ArrayList<>();
    private List<String> experimentalChanges = new ArrayList<>();
    private List<EvaluationMetricDeltaVO> metricDeltas = new ArrayList<>();
    private List<EvaluationSampleComparisonVO> samples = new ArrayList<>();
}
