package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import lombok.Data;

/** 口径忠实度评分汇总；缺失评分单独统计完成率，不以 N/A 或错误补分。 */
@Data
public class EvaluationFaithfulnessSummaryVO {
    private int totalSamples;
    private int scoredSamples;
    private int notApplicableSamples;
    private int errorSamples;
    private int missingSamples;
    private BigDecimal averageScore;
    private BigDecimal completionRate;
}
