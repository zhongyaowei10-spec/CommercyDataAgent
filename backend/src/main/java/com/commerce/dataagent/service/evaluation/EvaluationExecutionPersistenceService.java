package com.commerce.dataagent.service.evaluation;
import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationExecutionResult;
import com.commerce.dataagent.mapper.evaluation.*;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 评测控制库的短事务边界，绝不在此事务中调用模型或读取隔离事实。 */
@Service
public class EvaluationExecutionPersistenceService {
    private final EvaluationRunMapper runs;
    private final EvaluationAttemptMapper attempts;
    private final EvaluationRunSampleMapper samples;
    private final EvaluationRetrievalRecordMapper retrievals;
    private final EvaluationExecutionLinkMapper links;
    private final JsonMapper json = JsonMapper.builder().build();

    public EvaluationExecutionPersistenceService(EvaluationRunMapper runs, EvaluationAttemptMapper attempts,
            EvaluationRunSampleMapper samples, EvaluationRetrievalRecordMapper retrievals, EvaluationExecutionLinkMapper links) {
        this.runs=runs;this.attempts=attempts;this.samples=samples;this.retrievals=retrievals;this.links=links;
    }

    @Transactional
    public void claim(long run,long sample,long attempt) {
        KnowledgePermissions.requireAdmin();
        claimInternal(run,sample,attempt);
    }

    @Transactional
    public void claimInternal(long run,long sample,long attempt) {
        EvaluationRun parent = runs.lock(run);
        if (parent == null || !"RUNNING".equals(parent.getStatus()) || attempts.claim(attempt,run,sample)!=1) {
            throw new IllegalStateException("评测任务或尝试不可执行。");
        }
        String traceId = com.commerce.dataagent.integration.observability.ObservationContext.currentTraceId();
        if (traceId != null) {
            attempts.setTraceId(attempt, traceId);
        }
        samples.status(sample,"RUNNING");
    }

    @Transactional
    public void link(long run,long sample,long attempt,String baseline,String agent,Long conversation,Long turn) {
        KnowledgePermissions.requireAdmin();
        linkInternal(run,sample,attempt,baseline,agent,conversation,turn);
    }

    @Transactional
    public void linkInternal(long run,long sample,long attempt,String baseline,String agent,Long conversation,Long turn) {
        links.insert(run,sample,attempt,baseline,agent,conversation,turn);
    }

    @Transactional
    public void complete(long run,long sample,long attempt,EvaluationExecutionResult result,List<EvaluationRetrievalTrace> traces,Long turn) {
        KnowledgePermissions.requireAdmin();
        completeInternal(run,sample,attempt,result,traces,turn);
    }

    @Transactional
    public void completeInternal(long run,long sample,long attempt,EvaluationExecutionResult result,List<EvaluationRetrievalTrace> traces,Long turn) {
        EvaluationRun parent = runs.lock(run);
        if (parent == null || !"RUNNING".equals(parent.getStatus())) { throw new IllegalStateException("评测已停止。"); }
        store(run,sample,attempt,traces);
        if (turn != null) { links.turn(attempt,turn); }
        if (attempts.finish(attempt,"COMPLETED",json.writeValueAsString(result),null)!=1) {
            throw new IllegalStateException("评测尝试已结束。");
        }
        samples.status(sample,"COMPLETED");
    }

    @Transactional
    public void fail(long run,long sample,long attempt,List<EvaluationRetrievalTrace> traces) {
        KnowledgePermissions.requireAdmin();
        failInternal(run,sample,attempt,traces);
    }

    @Transactional
    public void failInternal(long run,long sample,long attempt,List<EvaluationRetrievalTrace> traces) {
        EvaluationRun parent = runs.lock(run);
        if (parent == null) { return; }
        EvaluationAttempt current = attempts.findById(attempt);
        if (current == null || !"RUNNING".equals(current.getStatus())) { return; }
        store(run,sample,attempt,traces);
        boolean cancelled = !"RUNNING".equals(parent.getStatus());
        attempts.finish(attempt,cancelled ? "CANCELLED" : "ERROR","{}",cancelled ? "RUN_STOPPED" : "EXECUTION_FAILED");
        samples.status(sample,cancelled ? "CANCELLED" : "ERROR");
    }

    private void store(long run,long sample,long attempt,List<EvaluationRetrievalTrace> traces) {
        for (int i=0;i<traces.size();i++) {
            EvaluationRetrievalTrace trace = traces.get(i);
            EvaluationRetrievalRecord record = new EvaluationRetrievalRecord();
            record.setRunId(run);record.setSampleId(sample);record.setAttemptId(attempt);record.setSequenceNo(i+1);
            record.setPhase(trace.getPhase());record.setSource(trace.getSource());record.setRequestedK(trace.getRequestedK());
            record.setEvidenceJson(json.writeValueAsString(trace));retrievals.insert(record);
        }
    }
}
