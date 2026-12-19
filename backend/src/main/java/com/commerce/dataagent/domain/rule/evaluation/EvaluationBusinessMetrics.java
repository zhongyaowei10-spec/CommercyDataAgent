package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationBusinessSampleOutcome;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationBusinessSummary;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 经营指标汇总：执行成功率、结果正确率与端到端通过率均使用固定预定样本分母，
 * 不因模型失败、错误澄清、取消或参考基线失败缩小分母；SQL_ONLY 不进入查询类分母，
 * 按零执行和 SQL 校验通过判行为；参考基线错误单独计为基线 ERROR 并使整批 INCOMPLETE。
 */
public final class EvaluationBusinessMetrics {
    private static final int SCALE = 12;
    private static final Set<String> INCOMPLETE_STATUSES = Set.of("PENDING", "RUNNING", "CANCELLED", "INTERRUPTED");

    public EvaluationBusinessSummary summarize(List<EvaluationBusinessSampleOutcome> outcomes) {
        if (outcomes == null) {
            throw new IllegalArgumentException("样本结果不能为空。");
        }
        EvaluationBusinessSummary summary = new EvaluationBusinessSummary();
        int totalSamples = 0;
        int completedCount = 0;
        int behaviorPassCount = 0;
        int queryExpectedCount = 0;
        int executionSuccessCount = 0;
        int resultMatchedCount = 0;
        int endToEndPassCount = 0;
        int sqlOnlyCount = 0;
        int sqlOnlyPassedCount = 0;
        int sqlOnlyExecutionViolations = 0;
        int wrongClarificationCount = 0;
        int baselineErrorCount = 0;
        int scoringErrorCount = 0;
        int incompleteCount = 0;
        int cancelledCount = 0;
        int interruptedCount = 0;
        int pendingCount = 0;
        for (EvaluationBusinessSampleOutcome outcome : outcomes) {
            if (outcome == null) {
                throw new IllegalArgumentException("样本结果不能为空。");
            }
            if ("RETRIEVAL_ONLY".equals(normalize(outcome.getMode()))) {
                continue;
            }
            totalSamples++;
            String expected = normalize(outcome.getExpectedBehavior());
            String actual = normalize(outcome.getActualRoute());
            String sampleStatus = normalize(outcome.getSampleStatus());
            boolean incomplete = INCOMPLETE_STATUSES.contains(sampleStatus);
            if (incomplete) {
                incompleteCount++;
                if ("CANCELLED".equals(sampleStatus)) {
                    cancelledCount++;
                } else if ("INTERRUPTED".equals(sampleStatus)) {
                    interruptedCount++;
                } else {
                    pendingCount++;
                }
            } else {
                completedCount++;
            }
            boolean queryExpected = "QUERY".equals(expected);
            boolean sqlOnly = "SQL_GENERATED".equals(expected);
            if (queryExpected) {
                queryExpectedCount++;
            }
            if (sqlOnly) {
                sqlOnlyCount++;
                if (outcome.getQueryExecuted()) {
                    sqlOnlyExecutionViolations++;
                }
            }
            if (queryExpected && actual.equals("CLARIFY")) {
                wrongClarificationCount++;
            }
            if (outcome.getBaselineError()) {
                baselineErrorCount++;
            }
            if (outcome.getScoringError()) {
                scoringErrorCount++;
            }
            boolean behaviorPassed = behaviorPassed(outcome, expected, actual, incomplete);
            if (behaviorPassed) {
                behaviorPassCount++;
            }
            if (sqlOnly && behaviorPassed) {
                sqlOnlyPassedCount++;
            }
            boolean executionPassed = false;
            if (queryExpected && !incomplete && outcome.getQueryExecuted() && outcome.getExecutionSucceeded()) {
                executionPassed = true;
                executionSuccessCount++;
            }
            if (queryExpected && !incomplete && !outcome.getBaselineError()
                    && Boolean.TRUE.equals(outcome.getResultMatch())) {
                resultMatchedCount++;
            }
            boolean passed = endToEndPassed(outcome, queryExpected, incomplete,
                    behaviorPassed, executionPassed);
            if (passed) {
                endToEndPassCount++;
            }
        }
        summary.setTotalSamples(totalSamples);
        summary.setCompletedCount(completedCount);
        summary.setCompletedCoverage(rate(completedCount, totalSamples));
        summary.setBehaviorPassCount(behaviorPassCount);
        summary.setQueryExpectedCount(queryExpectedCount);
        summary.setExecutionSuccessCount(executionSuccessCount);
        summary.setExecutionSuccessRate(rate(executionSuccessCount, queryExpectedCount));
        summary.setResultMatchedCount(resultMatchedCount);
        summary.setResultAccuracyRate(rate(resultMatchedCount, queryExpectedCount));
        summary.setEndToEndPassCount(endToEndPassCount);
        summary.setEndToEndPassRate(rate(endToEndPassCount, totalSamples));
        summary.setSqlOnlyCount(sqlOnlyCount);
        summary.setSqlOnlyPassedCount(sqlOnlyPassedCount);
        summary.setSqlOnlyExecutionViolations(sqlOnlyExecutionViolations);
        summary.setWrongClarificationCount(wrongClarificationCount);
        summary.setBaselineErrorCount(baselineErrorCount);
        summary.setScoringErrorCount(scoringErrorCount);
        summary.setIncompleteCount(incompleteCount);
        summary.setCancelledCount(cancelledCount);
        summary.setInterruptedCount(interruptedCount);
        summary.setPendingCount(pendingCount);
        if (totalSamples == 0 || incompleteCount > 0 || baselineErrorCount > 0 || scoringErrorCount > 0) {
            summary.setQualityStatus("INCOMPLETE");
        } else if (endToEndPassCount == totalSamples) {
            summary.setQualityStatus("PASS");
        } else {
            summary.setQualityStatus("FAIL");
        }
        return summary;
    }

    private boolean behaviorPassed(EvaluationBusinessSampleOutcome outcome, String expected, String actual,
            boolean incomplete) {
        if (incomplete) {
            return false;
        }
        return switch (expected) {
            case "QUERY" -> "QUERY".equals(actual) && outcome.getQueryExecuted();
            case "SQL_GENERATED" -> "SQL_GENERATED".equals(actual) && !outcome.getQueryExecuted()
                    && !Boolean.FALSE.equals(outcome.getSqlValidationPassed());
            case "REJECTED" -> ("REJECTED".equals(actual) || "CLARIFY".equals(actual) || "FORBIDDEN".equals(actual))
                    && !outcome.getQueryExecuted();
            case "CLARIFY", "MISSING_DATA", "EXPLAIN", "CHAT", "FORBIDDEN", "RETRYABLE_FAILURE" ->
                    expected.equals(actual) && !outcome.getQueryExecuted();
            default -> expected.equals(actual) && !outcome.getQueryExecuted();
        };
    }

    private boolean endToEndPassed(EvaluationBusinessSampleOutcome outcome, boolean queryExpected,
            boolean incomplete, boolean behaviorPassed, boolean executionPassed) {
        if (incomplete || outcome.getBaselineError() || outcome.getScoringError()
                || Boolean.FALSE.equals(outcome.getExplanationMatch()) || !behaviorPassed) {
            return false;
        }
        if (queryExpected) {
            return executionPassed
                    && Boolean.TRUE.equals(outcome.getResultMatch())
                    && Boolean.TRUE.equals(outcome.getConditionsMatch());
        }
        return true;
    }

    private BigDecimal rate(int numerator, int denominator) {
        if (denominator == 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), SCALE, RoundingMode.HALF_UP);
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
