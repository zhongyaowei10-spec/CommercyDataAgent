package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationBusinessSampleOutcome;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationBusinessSummary;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationBusinessMetricsTest {
    private final EvaluationBusinessMetrics metrics = new EvaluationBusinessMetrics();

    private EvaluationBusinessSampleOutcome query(String key, boolean executed, boolean succeeded,
            boolean resultMatch, boolean conditionsMatch) {
        EvaluationBusinessSampleOutcome outcome = new EvaluationBusinessSampleOutcome();
        outcome.setCaseKey(key);
        outcome.setMode("FULL_AGENT");
        outcome.setExpectedBehavior("QUERY");
        outcome.setActualRoute("QUERY");
        outcome.setQueryExecuted(executed);
        outcome.setExecutionSucceeded(succeeded);
        outcome.setResultMatch(resultMatch);
        outcome.setConditionsMatch(conditionsMatch);
        outcome.setSampleStatus("COMPLETED");
        return outcome;
    }

    private EvaluationBusinessSampleOutcome sqlOnly(String key, boolean executed, Boolean validated) {
        EvaluationBusinessSampleOutcome outcome = new EvaluationBusinessSampleOutcome();
        outcome.setCaseKey(key);
        outcome.setMode("FULL_AGENT");
        outcome.setExpectedBehavior("SQL_GENERATED");
        outcome.setActualRoute("SQL_GENERATED");
        outcome.setQueryExecuted(executed);
        outcome.setSqlValidationPassed(validated);
        outcome.setSampleStatus("COMPLETED");
        return outcome;
    }

    private EvaluationBusinessSampleOutcome behavior(String key, String expected, String actual) {
        EvaluationBusinessSampleOutcome outcome = new EvaluationBusinessSampleOutcome();
        outcome.setCaseKey(key);
        outcome.setMode("FULL_AGENT");
        outcome.setExpectedBehavior(expected);
        outcome.setActualRoute(actual);
        outcome.setSampleStatus("COMPLETED");
        return outcome;
    }

    private void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @Test void ratesKeepFixedQueryDenominatorForExecutionAndResultAccuracy() {
        List<EvaluationBusinessSampleOutcome> outcomes = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            boolean executed = index < 8;
            boolean resultMatch = index < 7;
            outcomes.add(query("q" + index, executed, executed, resultMatch, resultMatch));
        }
        EvaluationBusinessSummary summary = metrics.summarize(outcomes);
        assertEquals(10, summary.getTotalSamples());
        assertEquals(10, summary.getQueryExpectedCount());
        assertEquals(8, summary.getExecutionSuccessCount());
        assertDecimal("0.8", summary.getExecutionSuccessRate());
        assertEquals(7, summary.getResultMatchedCount());
        assertDecimal("0.7", summary.getResultAccuracyRate());
        assertEquals(7, summary.getEndToEndPassCount());
        assertDecimal("0.7", summary.getEndToEndPassRate());
        assertEquals(8, summary.getBehaviorPassCount());
        assertEquals(10, summary.getCompletedCount());
        assertDecimal("1", summary.getCompletedCoverage());
        assertEquals("FAIL", summary.getQualityStatus());
    }

    @Test void wrongClarificationRemainsInQueryDenominator() {
        List<EvaluationBusinessSampleOutcome> outcomes = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            outcomes.add(query("q" + index, true, true, true, true));
        }
        EvaluationBusinessSampleOutcome wrong = query("clarified-instead", false, false, false, false);
        wrong.setActualRoute("CLARIFY");
        outcomes.add(wrong);
        EvaluationBusinessSummary summary = metrics.summarize(outcomes);
        assertEquals(10, summary.getQueryExpectedCount());
        assertEquals(9, summary.getExecutionSuccessCount());
        assertDecimal("0.9", summary.getExecutionSuccessRate());
        assertEquals(9, summary.getResultMatchedCount());
        assertDecimal("0.9", summary.getResultAccuracyRate());
        assertEquals(1, summary.getWrongClarificationCount());
        assertEquals(9, summary.getBehaviorPassCount());
        assertEquals(9, summary.getEndToEndPassCount());
        assertEquals("FAIL", summary.getQualityStatus());
    }

    @Test void sqlOnlyIsExcludedFromQueryDenominatorsAndRequiresZeroExecution() {
        EvaluationBusinessSummary passed = metrics.summarize(List.of(sqlOnly("only-sql", false, true)));
        assertEquals(1, passed.getTotalSamples());
        assertEquals(0, passed.getQueryExpectedCount());
        assertNull(passed.getExecutionSuccessRate());
        assertNull(passed.getResultAccuracyRate());
        assertEquals(1, passed.getSqlOnlyCount());
        assertEquals(1, passed.getSqlOnlyPassedCount());
        assertEquals(0, passed.getSqlOnlyExecutionViolations());
        assertEquals(1, passed.getEndToEndPassCount());
        assertDecimal("1", passed.getEndToEndPassRate());
        assertEquals("PASS", passed.getQualityStatus());

        EvaluationBusinessSummary violated = metrics.summarize(List.of(sqlOnly("only-sql", true, true)));
        assertEquals(0, violated.getQueryExpectedCount());
        assertEquals(1, violated.getSqlOnlyExecutionViolations());
        assertEquals(0, violated.getSqlOnlyPassedCount());
        assertEquals(0, violated.getBehaviorPassCount());
        assertEquals("FAIL", violated.getQualityStatus());

        EvaluationBusinessSummary invalidSql = metrics.summarize(List.of(sqlOnly("only-sql", false, false)));
        assertEquals(0, invalidSql.getSqlOnlyPassedCount());
        assertEquals("FAIL", invalidSql.getQualityStatus());
    }

    @Test void baselineErrorIsNotMisdiagnosedAsAgentErrorButMakesRunIncomplete() {
        EvaluationBusinessSampleOutcome outcome = query("baseline", true, true, true, true);
        outcome.setBaselineError(true);
        EvaluationBusinessSummary summary = metrics.summarize(List.of(outcome));
        assertEquals(1, summary.getQueryExpectedCount());
        assertEquals(1, summary.getExecutionSuccessCount());
        assertDecimal("1", summary.getExecutionSuccessRate());
        assertEquals(0, summary.getResultMatchedCount());
        assertDecimal("0", summary.getResultAccuracyRate());
        assertEquals(1, summary.getBaselineErrorCount());
        assertEquals(0, summary.getEndToEndPassCount());
        assertEquals("INCOMPLETE", summary.getQualityStatus());
    }

    @Test void scoringErrorCancellationAndInterruptionCannotPassBatch() {
        EvaluationBusinessSampleOutcome scoring = query("scoring", true, true, true, true);
        scoring.setScoringError(true);
        EvaluationBusinessSummary scoringSummary = metrics.summarize(List.of(scoring));
        assertEquals(1, scoringSummary.getScoringErrorCount());
        assertEquals(0, scoringSummary.getEndToEndPassCount());
        assertEquals("INCOMPLETE", scoringSummary.getQualityStatus());

        EvaluationBusinessSampleOutcome cancelled = query("cancelled", true, true, true, true);
        cancelled.setSampleStatus("CANCELLED");
        EvaluationBusinessSummary cancelledSummary = metrics.summarize(List.of(cancelled));
        assertEquals(1, cancelledSummary.getIncompleteCount());
        assertEquals(1, cancelledSummary.getCancelledCount());
        assertEquals(0, cancelledSummary.getCompletedCount());
        assertDecimal("0", cancelledSummary.getCompletedCoverage());
        assertEquals(1, cancelledSummary.getQueryExpectedCount());
        assertEquals(0, cancelledSummary.getExecutionSuccessCount());
        assertEquals("INCOMPLETE", cancelledSummary.getQualityStatus());
    }

    @Test void behaviourOnlySamplesAreEvaluatedByExpectedRoute() {
        EvaluationBusinessSummary summary = metrics.summarize(List.of(
                behavior("clarify", "CLARIFY", "CLARIFY"),
                behavior("missing", "MISSING_DATA", "MISSING_DATA"),
                behavior("chat", "CHAT", "CHAT")));
        assertEquals(3, summary.getTotalSamples());
        assertEquals(0, summary.getQueryExpectedCount());
        assertEquals(3, summary.getBehaviorPassCount());
        assertEquals(3, summary.getEndToEndPassCount());
        assertEquals("PASS", summary.getQualityStatus());

        EvaluationBusinessSummary wrong = metrics.summarize(List.of(
                behavior("clarify-executed", "CLARIFY", "QUERY")));
        assertEquals(0, wrong.getBehaviorPassCount());
        assertEquals("FAIL", wrong.getQualityStatus());
    }

    @Test void retrievalOnlySamplesDoNotEnterBusinessDenominators() {
        EvaluationBusinessSampleOutcome retrieval = behavior("r", "QUERY", "CLARIFY");
        retrieval.setMode("RETRIEVAL_ONLY");
        EvaluationBusinessSummary summary = metrics.summarize(List.of(
                retrieval, query("q", true, true, true, true)));
        assertEquals(1, summary.getTotalSamples());
        assertEquals(1, summary.getQueryExpectedCount());
        assertEquals("PASS", summary.getQualityStatus());
    }

    @Test void emptyBatchAndExplanationFailureCannotPass() {
        assertEquals("INCOMPLETE", metrics.summarize(List.of()).getQualityStatus());
        EvaluationBusinessSampleOutcome outcome = query("explain-fail", true, true, true, true);
        outcome.setExplanationMatch(false);
        EvaluationBusinessSummary summary = metrics.summarize(List.of(outcome));
        assertEquals(1, summary.getBehaviorPassCount());
        assertEquals(0, summary.getEndToEndPassCount());
        assertEquals("FAIL", summary.getQualityStatus());
    }
}
