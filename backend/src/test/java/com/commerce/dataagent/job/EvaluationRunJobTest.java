package com.commerce.dataagent.job;

import com.commerce.dataagent.config.FailureThrottle;
import com.commerce.dataagent.service.evaluation.EvaluationRunService;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 轮询入口故障可见但不改变领取与重试语义。 */
class EvaluationRunJobTest {

    @Test
    void controlDatabaseFailureIsThrottledWithoutAlteringRetry() {
        EvaluationRunService runs = mock(EvaluationRunService.class);
        FailureThrottle throttle = mock(FailureThrottle.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("credential SECRET_PROBE"))
                .when(runs).processNext();
        EvaluationRunJob job = new EvaluationRunJob(runs, throttle);

        job.poll();

        verify(runs).processNext();
        verify(throttle).recordFailure(eq("evaluation.poll"), eq("CONTROL_DB_UNAVAILABLE"), anyLong());
        verifyNoMoreInteractions(runs, throttle);
    }

    @Test
    void successfulPollRecordsRecovery() {
        EvaluationRunService runs = mock(EvaluationRunService.class);
        FailureThrottle throttle = mock(FailureThrottle.class);
        EvaluationRunJob job = new EvaluationRunJob(runs, throttle);

        job.poll();

        verify(runs).processNext();
        verify(throttle).recordRecovery("evaluation.poll");
        verifyNoMoreInteractions(runs, throttle);
    }
}
