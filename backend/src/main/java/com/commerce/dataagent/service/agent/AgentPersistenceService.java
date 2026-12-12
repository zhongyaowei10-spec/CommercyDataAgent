package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.entity.AgentTurn;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import java.util.Objects;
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
        turn.setSnapshotJson(json.writeValueAsString(run));
        mapper.insertTurn(turn);
        run.setTurnId(turn.getId());
        if (run.getSqlMode()) { audit.save(run); }
        String confirmed = conversation.getConfirmedJson();
        String draft = conversation.getDraftJson();
        String pending = conversation.getPendingJson();
        if (!run.getSqlMode() && !run.getTrial() && run.getRoute() == RouteDecision.QUERY) {
            confirmed = json.writeValueAsString(run.getResolved());
            draft = null;
            pending = "[]";
        } else if (!run.getSqlMode() && !run.getTrial() && run.getRoute() == RouteDecision.CLARIFY) {
            AgentConditions unresolved = run.getDraft() == null ? run.getConfirmed() : run.getDraft();
            draft = json.writeValueAsString(run.getResolved() == null ? unresolved : run.getResolved());
            pending = json.writeValueAsString(run.getPendingFields());
        }
        // 失败、缺数据和解释不污染已确认条件；重试创建独立轮次且受 retry_of 唯一约束。
        int completed = mapper.complete(run.getConversationId(), run.getRunId(), confirmed, draft, pending);
        if (completed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "会话状态已变化。");
        }
    }
}
