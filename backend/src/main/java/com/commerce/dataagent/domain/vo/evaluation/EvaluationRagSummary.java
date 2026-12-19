package com.commerce.dataagent.domain.vo.evaluation;

import lombok.Data;

/** 一组样本的四项 RAG 指标汇总，N/A 与错误不计入宏平均分母。 */
@Data
public class EvaluationRagSummary {
    private int sampleCount;
    private EvaluationRagMetricStats recall;
    private EvaluationRagMetricStats precision;
    private EvaluationRagMetricStats mrr;
    private EvaluationRagMetricStats requiredCompleteness;
}
