package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import lombok.Data;

/**
 * 经营指标汇总。执行成功率与结果正确率固定使用应执行查询样本数作分母；
 * 取消、中断、基线错误或评分错误存在时整批状态为 INCOMPLETE，不能判为通过。
 */
@Data
public class EvaluationBusinessSummary {
    private int totalSamples;
    private int completedCount;
    private BigDecimal completedCoverage;
    private int behaviorPassCount;
    private int queryExpectedCount;
    private int executionSuccessCount;
    private BigDecimal executionSuccessRate;
    private int resultMatchedCount;
    private BigDecimal resultAccuracyRate;
    private int endToEndPassCount;
    private BigDecimal endToEndPassRate;
    private int sqlOnlyCount;
    private int sqlOnlyPassedCount;
    private int sqlOnlyExecutionViolations;
    private int wrongClarificationCount;
    private int baselineErrorCount;
    private int scoringErrorCount;
    private int incompleteCount;
    private int cancelledCount;
    private int interruptedCount;
    private int pendingCount;
    /** PASS、FAIL 或 INCOMPLETE。 */
    private String qualityStatus;
}
