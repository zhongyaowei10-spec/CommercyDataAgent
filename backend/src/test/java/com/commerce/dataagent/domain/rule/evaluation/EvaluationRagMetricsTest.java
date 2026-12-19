package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationRagSampleInput;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRetrievalTrace;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRetrievedHit;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationRagSampleResult;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationRagSummary;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationRagMetricsTest {
    private final EvaluationRagMetrics metrics = new EvaluationRagMetrics();

    private EvaluationRagSampleInput input(int k, String status, List<String> returned,
            List<List<String>> relevant, List<List<String>> required) {
        EvaluationRagSampleInput input = new EvaluationRagSampleInput();
        input.setK(k);
        input.setRetrievalStatus(status);
        input.setReturnedIds(returned == null ? new ArrayList<>() : new ArrayList<>(returned));
        input.setRelevantKnowledgeGroups(relevant);
        input.setRequiredKnowledgeGroups(required);
        return input;
    }

    private void assertDecimal(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @Test void formulaExampleMatchesSpecification() {
        EvaluationRagSampleResult result = metrics.evaluate(input(5, "SUCCESS",
                List.of("X", "A", "B", "Y", "Z"),
                List.of(List.of("A"), List.of("B"), List.of("C")), List.of(List.of("C"))));
        assertEquals("SUCCESS", result.getStatus());
        assertEquals(5, result.getActualReturnedCount());
        assertDecimal("0.666666666667", result.getRecall());
        assertDecimal("0.4", result.getPrecision());
        assertDecimal("0.5", result.getMrr());
        assertEquals(Boolean.FALSE, result.getRequiredComplete());
    }

    @Test void equivalenceGroupsAndDuplicateReturnedIdsAreHandled() {
        EvaluationRagSampleResult result = metrics.evaluate(input(5, "SUCCESS",
                List.of("X", "A2", "A2", "B2", "Y"),
                List.of(List.of("A", "A2"), List.of("B", "B2")), List.of(List.of("A"))));
        assertEquals(List.of("X", "A2", "B2", "Y"), result.getReturnedIds());
        assertEquals(4, result.getActualReturnedCount());
        assertDecimal("1", result.getRecall());
        assertDecimal("0.5", result.getPrecision());
        assertDecimal("0.5", result.getMrr());
        assertEquals(Boolean.TRUE, result.getRequiredComplete());
    }

    @Test void sameGroupDifferentRelevantEntriesBothCountInPrecision() {
        EvaluationRagSampleResult result = metrics.evaluate(input(5, "SUCCESS",
                List.of("A", "A2"), List.of(List.of("A", "A2")), null));
        assertDecimal("1", result.getRecall());
        assertDecimal("1", result.getPrecision());
        assertDecimal("1", result.getMrr());
        assertNull(result.getRequiredComplete());
    }

    @Test void zeroReturnWithStandardKnowledgeScoresZero() {
        EvaluationRagSampleResult result = metrics.evaluate(input(5, "SUCCESS", List.of(),
                List.of(List.of("A")), List.of(List.of("A"))));
        assertEquals("SUCCESS", result.getStatus());
        assertEquals(0, result.getActualReturnedCount());
        assertDecimal("0", result.getRecall());
        assertDecimal("0", result.getPrecision());
        assertDecimal("0", result.getMrr());
        assertEquals(Boolean.FALSE, result.getRequiredComplete());
    }

    @Test void unlabelledAndAuditedEmptyAreBothNotApplicableButDistinct() {
        EvaluationRagSampleResult unlabelled = metrics.evaluate(input(5, "SUCCESS",
                List.of("A", "B"), null, null));
        assertEquals("NOT_APPLICABLE", unlabelled.getStatus());
        assertEquals("UNLABELLED", unlabelled.getApplicabilityReason());
        assertNull(unlabelled.getRecall());
        assertNull(unlabelled.getPrecision());
        assertNull(unlabelled.getMrr());
        assertNull(unlabelled.getRequiredComplete());
        assertEquals(0, unlabelled.getUnrelatedRecallCount());

        EvaluationRagSampleResult empty = metrics.evaluate(input(5, "SUCCESS",
                List.of("X", "Y", "X"), List.of(), List.of()));
        assertEquals("NOT_APPLICABLE", empty.getStatus());
        assertEquals("AUDITED_EMPTY", empty.getApplicabilityReason());
        assertNull(empty.getRecall());
        assertNull(empty.getPrecision());
        assertNull(empty.getMrr());
        assertNull(empty.getRequiredComplete());
        assertEquals(2, empty.getUnrelatedRecallCount());
    }

    @Test void topKLimitsDeduplicatedReturnedList() {
        EvaluationRagSampleResult result = metrics.evaluate(input(2, "SUCCESS",
                List.of("X", "A", "B"), List.of(List.of("A"), List.of("B")), null));
        assertEquals(List.of("X", "A"), result.getReturnedIds());
        assertDecimal("0.5", result.getRecall());
        assertDecimal("0.5", result.getPrecision());
        assertDecimal("0.5", result.getMrr());

        EvaluationRagSampleResult deduplicated = metrics.evaluate(input(2, "SUCCESS",
                List.of("A", "A", "B"), List.of(List.of("A"), List.of("B")), null));
        assertEquals(List.of("A", "B"), deduplicated.getReturnedIds());
        assertDecimal("1", deduplicated.getRecall());
        assertDecimal("1", deduplicated.getPrecision());
    }

    @Test void retrievalErrorIsNotTreatedAsZeroReturn() {
        EvaluationRagSampleResult result = metrics.evaluate(input(5, "ERROR", List.of("A"),
                List.of(List.of("A")), List.of(List.of("A"))));
        assertEquals("ERROR", result.getStatus());
        assertEquals("RETRIEVAL_ERROR", result.getApplicabilityReason());
        assertNull(result.getRecall());
        assertNull(result.getPrecision());
        assertNull(result.getMrr());
        assertNull(result.getRequiredComplete());
    }

    @Test void macroAverageUsesOnlyApplicableSamplesAndReportsDenominators() {
        List<EvaluationRagSampleResult> samples = List.of(
                metrics.evaluate(input(5, "SUCCESS", List.of("A"), List.of(List.of("A")), List.of(List.of("A")))),
                metrics.evaluate(input(5, "SUCCESS", List.of("B"), List.of(List.of("A")), List.of(List.of("A")))),
                metrics.evaluate(input(5, "SUCCESS", List.of("X"), null, null)),
                metrics.evaluate(input(5, "SUCCESS", List.of("X"), List.of(), List.of())),
                metrics.evaluate(input(5, "ERROR", List.of(), List.of(List.of("A")), List.of(List.of("A")))),
                metrics.evaluate(input(5, "SUCCESS", List.of("A"), List.of(List.of("A")), null)));
        EvaluationRagSummary summary = metrics.summarize(samples);
        assertEquals(6, summary.getSampleCount());
        assertEquals(3, summary.getRecall().getApplicableCount());
        assertEquals(2, summary.getRecall().getNotApplicableCount());
        assertEquals(1, summary.getRecall().getErrorCount());
        assertDecimal("0.666666666667", summary.getRecall().getValue());
        assertDecimal("0.666666666667", summary.getPrecision().getValue());
        assertDecimal("0.666666666667", summary.getMrr().getValue());
        assertEquals(2, summary.getRequiredCompleteness().getApplicableCount());
        assertEquals(3, summary.getRequiredCompleteness().getNotApplicableCount());
        assertEquals(1, summary.getRequiredCompleteness().getErrorCount());
        assertEquals(Integer.valueOf(1), summary.getRequiredCompleteness().getNumerator());
        assertEquals(Integer.valueOf(2), summary.getRequiredCompleteness().getDenominator());
        assertDecimal("0.5", summary.getRequiredCompleteness().getValue());
    }

    @Test void summaryReturnsNullAverageWhenNoApplicableSamples() {
        EvaluationRagSummary summary = metrics.summarize(List.of(
                metrics.evaluate(input(5, "SUCCESS", List.of("X"), null, null))));
        assertNull(summary.getRecall().getValue());
        assertEquals(0, summary.getRecall().getApplicableCount());
        assertEquals(1, summary.getRecall().getNotApplicableCount());
        assertNull(summary.getRequiredCompleteness().getValue());
    }

    @Test void fromTraceOnlyUsesAcceptedHitsInOriginalRankOrder() {
        EvaluationRetrievalTrace trace = new EvaluationRetrievalTrace();
        trace.setRequestedK(5);
        trace.setStatus("SUCCESS");
        trace.getHits().add(hit(1, "X", "ACCEPTED"));
        trace.getHits().add(hit(2, "A", "ACCEPTED"));
        trace.getHits().add(hit(3, "B", "WRONG_VERSION"));
        trace.getHits().add(hit(4, "C", "ACCEPTED"));
        EvaluationRagSampleResult result = metrics.fromTrace(trace,
                List.of(List.of("A"), List.of("B"), List.of("C")), null);
        assertEquals(List.of("X", "A", "C"), result.getReturnedIds());
        assertDecimal("0.666666666667", result.getRecall());
        assertDecimal("0.666666666667", result.getPrecision());
        assertDecimal("0.5", result.getMrr());

        trace.setStatus("ERROR");
        EvaluationRagSampleResult error = metrics.fromTrace(trace, List.of(List.of("A")), null);
        assertEquals("ERROR", error.getStatus());

        EvaluationRetrievalTrace failedWithoutK = new EvaluationRetrievalTrace();
        failedWithoutK.setStatus("ERROR");
        assertEquals("ERROR", metrics.fromTrace(failedWithoutK, List.of(List.of("A")), null).getStatus());
    }

    @Test void rejectsInvalidKOrEmptyGroup() {
        assertThrows(IllegalArgumentException.class, () -> metrics.evaluate(input(0, "SUCCESS", List.of(),
                List.of(List.of("A")), null)));
        assertThrows(IllegalArgumentException.class, () -> metrics.evaluate(input(5, "SUCCESS", List.of("A"),
                List.of(List.of()), null)));
    }

    private EvaluationRetrievedHit hit(int rank, String id, String reason) {
        EvaluationRetrievedHit hit = new EvaluationRetrievedHit();
        hit.setRank(rank);
        hit.setEntryId(id);
        hit.setReason(reason);
        return hit;
    }
}
