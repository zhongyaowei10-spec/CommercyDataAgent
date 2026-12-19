package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import lombok.Data;

/** 任务样本与最新评分进度；执行错误与评分错误分别计数。 */
@Data
public class EvaluationRunProgressVO {
    private int totalSamples;
    private int pendingSamples;
    private int runningSamples;
    private int completedSamples;
    private int errorSamples;
    private int cancelledSamples;
    private int interruptedSamples;
    private int scoreSuccess;
    private int scoreNotApplicable;
    private int scoreError;
    private BigDecimal completedRatio;
}
