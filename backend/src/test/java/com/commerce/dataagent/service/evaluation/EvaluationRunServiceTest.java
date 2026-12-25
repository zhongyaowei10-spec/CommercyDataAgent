package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.integration.evaluation.*;
import com.commerce.dataagent.mapper.evaluation.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EvaluationRunServiceTest {
    private final EvaluationExecutionService execution = mock(EvaluationExecutionService.class);
    private final EvaluationRunPersistenceService persistence = mock(EvaluationRunPersistenceService.class);
    private final EvaluationCaseMapper cases = mock(EvaluationCaseMapper.class);
    private final EvaluationRunMapper runs = mock(EvaluationRunMapper.class);
    private final EvaluationRunSampleMapper samples = mock(EvaluationRunSampleMapper.class);
    private final EvaluationAttemptMapper attempts = mock(EvaluationAttemptMapper.class);
    private final EvaluationScoreMapper scores = mock(EvaluationScoreMapper.class);
    private final EvaluationRetrievalRecordMapper retrievals = mock(EvaluationRetrievalRecordMapper.class);
    private final EvaluationScoringProperties scoring = new EvaluationScoringProperties();
    private final EvaluationRunProperties properties = new EvaluationRunProperties();
    private final RagasClient ragas = mock(RagasClient.class);
    private final EvaluationRunService service = new EvaluationRunService(execution, persistence, cases, runs,
            samples, attempts, scores, retrievals, scoring, properties, ragas, Runnable::run,
            Clock.fixed(Instant.parse("2026-12-12T04:00:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void admin() {
        scoring.setJudgeModel("deepseek-chat");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void deniesAllRunEntryPointsForNonAdminBeforePersistence() {
        for (String role : List.of("OPERATOR", "CUSTOMER")) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    "user", "", List.of(new SimpleGrantedAuthority("ROLE_" + role))));
            assertThrows(AccessDeniedException.class, () -> service.create(new EvaluationRunStartRequest()));
            assertThrows(AccessDeniedException.class, () -> service.list(20, 0));
            assertThrows(AccessDeniedException.class, () -> service.read(1));
            assertThrows(AccessDeniedException.class, () -> service.cancel(1));
            assertThrows(AccessDeniedException.class, () -> service.retry(1));
            assertThrows(AccessDeniedException.class, () -> service.rescore(1));
        }
        verifyNoInteractions(execution, persistence, cases, runs, samples, attempts, scores, retrievals, ragas);
    }

    @Test
    void validatesCreateRequestAndMapsBaselineFailures() {
        EvaluationRunStartRequest invalid = new EvaluationRunStartRequest();
        EvaluationFailure issues = assertThrows(EvaluationFailure.class, () -> service.create(invalid));
        assertEquals(400, issues.getStatusCode().value());
        assertFalse(issues.getBody().toString().isBlank());

        EvaluationRunStartRequest request = validRequest();
        when(execution.prepare(anyLong(), anyString(), anyString(), any(Instant.class), anyInt(), anyString()))
                .thenThrow(new IllegalArgumentException("private detail"));
        EvaluationFailure mapped = assertThrows(EvaluationFailure.class, () -> service.create(request));
        assertEquals(400, mapped.getStatusCode().value());
        assertFalse(mapped.getBody().toString().contains("private detail"));

        when(execution.prepare(anyLong(), anyString(), anyString(), any(Instant.class), anyInt(), anyString()))
                .thenThrow(new IllegalStateException("private connection"));
        AnalyticsFailure unavailable = assertThrows(AnalyticsFailure.class, () -> service.create(request));
        assertEquals(503, unavailable.getStatusCode().value());
        assertFalse(unavailable.getBody().toString().contains("private connection"));
        verifyNoInteractions(persistence);
    }

    @Test
    void createPersistsQueuedRunAndPendingSamplesInShortTransaction() {
        EvaluationRunStartRequest request = validRequest();
        EvaluationRunContext context = context();
        when(execution.prepare(anyLong(), anyString(), anyString(), any(Instant.class), anyInt(), anyString())).thenReturn(context);
        EvaluationCase item = new EvaluationCase();
        item.setId(5L);
        item.setDatasetVersionId(7L);
        item.setQuestion("问题");
        when(cases.list(7L)).thenReturn(List.of(item));
        EvaluationRun[] saved = new EvaluationRun[1];
        doAnswer(invocation -> {
            EvaluationRun run = invocation.getArgument(0);
            run.setId(11L);
            run.setCreatedAt(Instant.parse("2026-12-12T04:00:01Z"));
            saved[0] = run;
            return null;
        }).when(persistence).createRun(any(), anyList());
        when(runs.findById(11L)).thenAnswer(invocation -> saved[0]);
        when(samples.list(11L)).thenReturn(List.of());
        EvaluationRunVO view = service.create(request);
        assertEquals(11L, view.getId());
        assertEquals("QUEUED", view.getStatus());
        assertEquals("admin", saved[0].getRequestedBy());
        assertEquals("QUEUED", saved[0].getStatus());
        assertEquals("INCOMPLETE", saved[0].getQualityStatus());
        assertTrue(saved[0].getConfigJson().contains("\"judgeConfigHash\""));
        verify(persistence).createRun(any(EvaluationRun.class), argThat(rows -> rows.size() == 1
                && "PENDING".equals(rows.get(0).getStatus()) && rows.get(0).getCaseId() == 5L));
        assertNotNull(view.getCreatedAt());
        assertEquals(5L, item.getId());
    }

    @Test
    void disabledEntryBlocksMutationButKeepsReadAndProcessNoop() {
        properties.setEnabled(false);
        EvaluationRunVO existing = new EvaluationRunVO();
        EvaluationRun row = new EvaluationRun();
        row.setId(3L);
        row.setStatus("COMPLETED");
        row.setConfigJson("{}");
        when(runs.findById(3L)).thenReturn(row);
        when(samples.list(3L)).thenReturn(List.of());
        when(scores.latestStatuses(3L)).thenReturn(List.of());
        assertThrows(AnalyticsFailure.class, () -> service.create(validRequest()));
        assertThrows(AnalyticsFailure.class, () -> service.retry(3L));
        assertThrows(AnalyticsFailure.class, () -> service.rescore(3L));
        assertEquals(3L, service.read(3L).getId());
        service.processNext();
        verifyNoInteractions(persistence, execution, ragas);
        verify(runs, never()).nextQueued();
        assertNotNull(existing);
    }

    @Test
    void rescoreRejectsRunningRunAndRetryDelegates() {
        EvaluationRun running = new EvaluationRun();
        running.setId(4L);
        running.setStatus("RUNNING");
        running.setConfigJson(contextJson());
        when(runs.findById(4L)).thenReturn(running);
        assertThrows(EvaluationFailure.class, () -> service.rescore(4L));

        EvaluationRun waiting = new EvaluationRun();
        waiting.setId(6L);
        waiting.setStatus("INTERRUPTED");
        waiting.setConfigJson(contextJson());
        when(runs.findById(6L)).thenReturn(waiting);
        when(samples.list(6L)).thenReturn(List.of());
        when(scores.latestStatuses(6L)).thenReturn(List.of());
        assertEquals(6L, service.retry(6L).getId());
        verify(persistence).retry(6L);
    }

    @Test
    void unexpectedExecutionLoopFailureMarksRunFailed() {
        EvaluationRun running = new EvaluationRun();
        running.setId(8L);
        running.setStatus("RUNNING");
        running.setConfigJson(contextJson());
        when(runs.nextQueued()).thenReturn(8L);
        when(runs.claim(eq(8L), anyString(), any(Instant.class))).thenReturn(1);
        when(runs.findById(8L)).thenReturn(running);
        when(samples.list(8L)).thenThrow(new IllegalStateException("database failure"));
        service.processNext();
        verify(persistence).failRun(eq(8L), anyString());
    }

    private EvaluationRunStartRequest validRequest() {
        EvaluationRunStartRequest request = new EvaluationRunStartRequest();
        request.setDatasetVersionId(7L);
        request.setBaselineId("golden-core");
        request.setBaselineHash("b".repeat(64));
        request.setAsOf(Instant.parse("2026-12-12T04:00:00Z"));
        request.setTopK(5);
        request.setMode("FULL_AGENT");
        return request;
    }

    private EvaluationRunContext context() {
        EvaluationRunContext context = new EvaluationRunContext();
        context.setDatasetVersionId(7L);
        context.setRuleVersion("V1");
        context.setKnowledgeIndexVersion("V1");
        context.setModelId("model-test");
        context.setTopK(5);
        context.setJudgeConfigId(scoring.getJudgeConfigId());
        context.setJudgeConfigHash(scoring.judgeConfigHash());
        context.setJudgeEngineVersion(scoring.getJudgeEngineVersion());
        context.setJudgePromptVersion(scoring.getJudgePromptVersion());
        context.setJudgeModel(scoring.getJudgeModel());
        com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.identity(context);
        return context;
    }

    private String contextJson() {
        return new tools.jackson.databind.json.JsonMapper().writeValueAsString(context());
    }
}
