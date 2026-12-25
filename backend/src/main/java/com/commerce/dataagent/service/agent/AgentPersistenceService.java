package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.entity.AgentTurn;
import com.commerce.dataagent.domain.rule.agent.AgentFailureMessage;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import java.util.Objects;
import com.commerce.dataagent.domain.dto.sql.SqlLoopState;
import tools.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** 只在抢占与提交时持有短事务，远程调用不占用数据库行锁。 */
@Service
public class AgentPersistenceService {
    private final AgentConversationMapper mapper;
    private final JsonMapper json = JsonMapper.builder().build();
    private final com.commerce.dataagent.service.sql.SqlAuditService audit;
    public AgentPersistenceService(AgentConversationMapper mapper) { this(mapper,null); }
    @org.springframework.beans.factory.annotation.Autowired
    public AgentPersistenceService(AgentConversationMapper mapper,com.commerce.dataagent.service.sql.SqlAuditService audit) { this.mapper=mapper;this.audit=audit; }

    /** 执行权持久化：在短事务中确认会话归属并登记运行令牌，拒绝同一会话的并发写入；远程调用在事务外执行。 */
    @Transactional
    public AgentConversation claim(long id, long owner, String token) {
        AgentConversation owned = mapper.owned(id, owner);
        if (owned == null) {
            throw new AccessDeniedException("会话不存在或不属于当前用户。");
        }
        int claimed = mapper.claim(id, owner, token);
        if (claimed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该会话正在回答，请稍后再试。");
        }
        return mapper.owned(id, owner);
    }

    /** 上下文与历史持久化：同事务追加轮次快照及 SQL 审计，按固定指标的成功/澄清路线更新确认或草稿条件；失败不污染确认条件。 */
    @Transactional
    public void save(AgentRunState run) {
        AgentConversation conversation = mapper.lockOwned(run.getConversationId(), run.getOwnerId());
        if (conversation == null || !Objects.equals(conversation.getRunToken(), run.getRunId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "本轮执行权已失效，请刷新会话。");
        }
        AgentTurn turn = new AgentTurn();
        turn.setConversationId(run.getConversationId());
        turn.setRunId(run.getRunId());
        turn.setRetryOf(run.getRetryOf());
        turn.setQuestion(run.getQuestion());
        turn.setReleaseVersion(run.getReleaseVersion());
        turn.setStatus(run.getRoute().name());
        turn.setDurationMs(run.getDurationMs());
        turn.setSnapshotJson(snapshot(run));
        turn.setTraceId(com.commerce.dataagent.integration.observability.ObservationContext.currentTraceId());
        mapper.insertTurn(turn);
        run.setTurnId(turn.getId());
        if (run.getReleaseVersion()!=null && run.getSqlAsOf()!=null && run.getChatIntent()!=null
                && (run.getChatIntent().getAction()==ChatAction.QUERY || run.getChatIntent().getAction()==ChatAction.GENERATE_SQL)) { audit.save(run); }
        String confirmed = conversation.getConfirmedJson();
        String draft = conversation.getDraftJson();
        String pending = conversation.getPendingJson();
        if (!run.getTrial() && (run.getRoute() == RouteDecision.QUERY || run.getRoute() == RouteDecision.SQL_GENERATED)) {
            confirmed = json.writeValueAsString(run.getResolved());
            draft = null;
            pending = "[]";
        } else if (!run.getTrial() && run.getRoute() == RouteDecision.CLARIFY && run.getFailureCode() == null) {
            // 版本失效等终止提示不能覆盖会话内等待用户补充的任务。
            AgentConditions unresolved = run.getDraft() == null ? run.getConfirmed() : run.getDraft();
            ConversationDraft task=new ConversationDraft();task.setConditions(run.getResolved() == null ? unresolved : run.getResolved());task.setPreference(run.getOutputPreference());
            draft = json.writeValueAsString(task);
            pending = json.writeValueAsString(run.getPendingFields());
        }
        // 失败、缺数据和解释不污染已确认条件；重试创建独立轮次且受 retry_of 唯一约束。
        int completed = mapper.complete(run.getConversationId(), run.getRunId(), confirmed, draft, pending);
        if (completed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "会话状态已变化。");
        }
    }

    /** 只投影历史展示、显式重试和审计用到的字段，图内任务和原始模型响应不参与序列化。 */
    private String snapshot(AgentRunState run) {
        ObjectNode saved = json.createObjectNode();
        saved.set("protocolVersion", json.valueToTree(run.getProtocolVersion()));
        saved.put("runId", run.getRunId());
        saved.put("conversationId", run.getConversationId());
        saved.put("question", run.getQuestion());
        saved.put("trial", run.getTrial());
        saved.put("sqlMode", run.getSqlMode());
        saved.set("retryOf", json.valueToTree(run.getRetryOf()));
        saved.set("startedAt", json.valueToTree(run.getStartedAt()));
        saved.put("durationMs", run.getDurationMs());
        saved.put("releaseVersion", run.getReleaseVersion());
        saved.put("schemaVersion", run.getSchemaVersion());
        saved.set("sqlAsOf", json.valueToTree(run.getSqlAsOf()));
        saved.set("request", json.valueToTree(run.getRequest()));
        saved.set("chatIntent", json.valueToTree(run.getChatIntent()));
        saved.set("confirmed", json.valueToTree(run.getConfirmed()));
        saved.set("draft", json.valueToTree(run.getDraft()));
        saved.set("resolved", json.valueToTree(run.getResolved()));
        saved.set("pendingFields", json.valueToTree(run.getPendingFields()));
        saved.set("pendingPreference", json.valueToTree(run.getPendingPreference()));
        saved.set("outputPreference", json.valueToTree(run.getOutputPreference()));
        saved.set("route", json.valueToTree(run.getRoute()));
        saved.set("executionStatus", json.valueToTree(run.getExecutionStatus()));
        saved.set("path", json.valueToTree(run.getPath()));
        saved.put("failureCode", run.getFailureCode());
        String message = run.getMessage();
        if (run.getRoute() == RouteDecision.RETRYABLE_FAILURE) {
            message = AgentFailureMessage.forCode(run.getFailureCode());
        }
        saved.put("message", message);
        saved.set("dashboard", json.valueToTree(run.getDashboard()));
        saved.set("evidence", json.valueToTree(run.getEvidence()));

        // 已校验查询即使执行超时也保留内部审计，不能由原始候选补齐 SQL 或参数。
        if (run.getValidatedSql() != null) {
            saved.set("validatedSql", json.valueToTree(run.getValidatedSql()));
            saved.set("comparisonSql", json.valueToTree(run.getComparisonSql()));
            saved.set("sqlResult", json.valueToTree(run.getSqlResult()));
            saved.set("comparisonResult", json.valueToTree(run.getComparisonResult()));
            boolean success = run.getRoute() == RouteDecision.QUERY || run.getRoute() == RouteDecision.SQL_GENERATED;
            if (success && run.getSqlCandidate() != null && run.getSqlCandidate().getCalculation() != null) {
                saved.putObject("sqlCandidate").put("calculation", run.getSqlCandidate().getCalculation());
            }
        }
        SqlLoopState loop = run.getSqlLoopState();
        ObjectNode summary = saved.putObject("sqlLoopState");
        summary.put("modelCallCount", loop.getModelCallCount());
        summary.put("generationCount", loop.getGenerationCount());
        summary.put("toolRoundCount", loop.getToolRoundCount());
        summary.put("toolCallCount", loop.getToolCallCount());
        summary.put("repairCount", loop.getRepairCount());
        summary.put("lastValidationCode", loop.getLastValidationCode());
        summary.set("lastValidationTarget", json.valueToTree(loop.getLastValidationTarget()));
        summary.put("terminationReason", loop.getTerminationReason());
        saved.putObject("sqlToolState").set("toolCallRecords", json.valueToTree(run.getSqlToolState().getToolCallRecords()));
        return json.writeValueAsString(saved);
    }
}
