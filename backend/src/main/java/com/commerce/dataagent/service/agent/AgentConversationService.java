package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.entity.AgentTurn;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import com.commerce.dataagent.domain.vo.agent.*;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** 当前用户会话用例，所有入口先校验角色和资源归属。 */
@Service
public class AgentConversationService {
    private final AgentConversationMapper mapper;
    private final AgentPersistenceService persistence;
    private final UnaryOperator<AgentRunState> graph;
    private final Clock clock;
    private final com.commerce.dataagent.service.sql.SqlAgentService sql;
    private final JsonMapper json = JsonMapper.builder().build();

    public AgentConversationService(AgentConversationMapper mapper, AgentPersistenceService persistence,
                                     UnaryOperator<AgentRunState> graph, Clock clock) {
        this(mapper,persistence,graph,clock,null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public AgentConversationService(AgentConversationMapper mapper,AgentPersistenceService persistence,
            UnaryOperator<AgentRunState> graph,Clock clock,com.commerce.dataagent.service.sql.SqlAgentService sql) {
        this.mapper=mapper;this.persistence=persistence;this.graph=graph;this.clock=clock;this.sql=sql;
    }

    /** 看板实际条件仅在创建时复制；普通创建从空条件开始。 */
    public AgentConversationVO start(AgentStartRequest request) {
        long owner = owner();
        AgentConditions initial = request == null ? null : request.getInitialConditions();
        if (initial != null) {
            // 看板仅接受已经解析的实际起止时刻，禁止动态 period 混入历史快照。
            new AgentRoutingRules(new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(clock)).validateConditions(initial);
            if ((initial.getRangeStart() == null) != (initial.getRangeEnd() == null)) {
                throw AnalyticsFailure.invalid("请提供完整的看板起止时刻。");
            }
        }
        AgentConversation conversation = new AgentConversation();
        String mode=request==null ? "METRIC" : request.getMode();
        if (!java.util.Set.of("METRIC","SQL").contains(String.valueOf(mode))) { throw AnalyticsFailure.invalid("问数模式无效。"); }
        if ("SQL".equals(mode) && (sql==null || !sql.enabled())) { throw AnalyticsFailure.invalid("SQL问数尚未启用。"); }
        conversation.setMode(mode);
        conversation.setOwnerId(owner);
        conversation.setInitialJson(json.writeValueAsString(AgentRoutingRules.copy(initial)));
        conversation.setConfirmedJson(conversation.getInitialJson());
        mapper.create(conversation);
        return view(requireOwned(conversation.getId(), owner), false);
    }

    public List<AgentConversationVO> list() {
        long owner = owner();
        List<AgentConversationVO> result = new ArrayList<>();
        for (AgentConversation conversation : mapper.list(owner)) {
            result.add(view(conversation, false));
        }
        return result;
    }

    public AgentConversationVO detail(long id) {
        return view(requireOwned(id, owner()), true);
    }

    /** 归属校验后串行运行本轮，重新取得生效版本并追加审计。 */
    public AgentTurnVO ask(long id, AgentTurnRequest request) {
        long owner = owner();
        requireOwned(id, owner);
        String question = request == null ? null : request.getQuestion();
        validateQuestion(question);
        return run(id, owner, question.strip(), null, null, false);
    }

    /** 沿原输入与条件追加重试轮；同一原轮重复提交返回已有重试结果。 */
    public AgentTurnVO retry(long id, long turnId) {
        long owner = owner();
        requireOwned(id, owner);
        AgentTurn original = mapper.turn(id, turnId);
        if (original == null || !RouteDecision.RETRYABLE_FAILURE.name().equals(original.getStatus())) {
            throw AnalyticsFailure.invalid("只能重试当前会话中的失败轮次。");
        }
        AgentTurn already = mapper.retried(id, turnId);
        if (already != null) {
            return turnView(already);
        }
        AgentRunState previous = json.readValue(original.getSnapshotJson(), AgentRunState.class);
        previous.setTurnId(original.getId());
        return run(id, owner, original.getQuestion(), previous, null, false);
    }

    /** 管理员专用试问保留候选审计，不提交普通确认条件。 */
    public AgentTurnVO trial(String version, AgentTurnRequest request) {
        com.commerce.dataagent.security.KnowledgePermissions.requireAdmin();
        validateQuestion(request == null ? null : request.getQuestion());
        AgentConversationVO conversation = start(new AgentStartRequest());
        return run(conversation.getId(), owner(), request.getQuestion().strip(), null, version, true);
    }

    public AgentTurnVO trialSql(String version,AgentTurnRequest request) {
        com.commerce.dataagent.security.KnowledgePermissions.requireAdmin();
        validateQuestion(request==null ? null : request.getQuestion());
        AgentStartRequest start=new AgentStartRequest();start.setMode("SQL");
        AgentConversationVO conversation=start(start);
        return run(conversation.getId(),owner(),request.getQuestion().strip(),null,version,true);
    }

    private AgentTurnVO run(long id, long owner, String question, AgentRunState previous, String version, boolean trial) {
        String token = UUID.randomUUID().toString();
        AgentConversation conversation = persistence.claim(id, owner, token);
        try {
            // 并发重复重试在持有执行权后再检查，避免重复生成新轮次。
            if (previous != null) {
                AgentTurn existing = mapper.retried(id, previous.getTurnId());
                if (existing != null) {
                    return turnView(existing);
                }
            }
            AgentRunState state = new AgentRunState();
            state.setSqlMode("SQL".equals(conversation.getMode()));
            state.setConversationId(id); state.setRunId(token); state.setOwnerId(owner);
            state.setOwnerName(AnalyticsPermissions.requireOperator()); state.setQuestion(question);
            state.setStartedNanos(System.nanoTime()); state.setStartedAt(clock.instant()); state.setTrial(trial); state.setReleaseVersion(version);
            state.setConfirmed(json.readValue(conversation.getConfirmedJson(), AgentConditions.class));
            state.setPendingFields(new ArrayList<>(java.util.Arrays.asList(
                    json.readValue(conversation.getPendingJson(), String[].class))));
            if (conversation.getDraftJson() != null) {
                state.setDraft(json.readValue(conversation.getDraftJson(), AgentConditions.class));
            }
            if (previous != null) {
                state.setRetryOf(previous.getTurnId());
                state.setSqlAsOf(previous.getSqlAsOf());
                state.setConfirmed(previous.getConfirmed()); state.setDraft(previous.getDraft());
                state.setCandidate(previous.getCandidate()); state.setResolved(previous.getResolved());
                state.setPendingFields(previous.getPendingFields());
            }
            AgentRunState completed = graph.apply(state);
            return turnView(mapper.turn(id, completed.getTurnId()));
        } finally {
            mapper.release(id, token);
        }
    }

    private long owner() {
        String name = AnalyticsPermissions.requireOperator();
        Long owner = mapper.ownerId(name);
        if (owner == null) {
            throw new AccessDeniedException("经营身份已失效。");
        }
        return owner;
    }

    private AgentConversation requireOwned(long id, long owner) {
        AgentConversation conversation = mapper.owned(id, owner);
        if (conversation == null) {
            throw new AccessDeniedException("会话不存在或不属于当前用户。");
        }
        return conversation;
    }

    private void validateQuestion(String question) {
        if (question == null || question.isBlank() || question.length() > 1000) {
            throw AnalyticsFailure.invalid("请输入 1 至 1000 字的问题。");
        }
    }

    private AgentConversationVO view(AgentConversation conversation, boolean includeTurns) {
        AgentConversationVO view = new AgentConversationVO();
        view.setMode(conversation.getMode()); view.setId(conversation.getId()); view.setCreatedAt(conversation.getCreatedAt());
        view.setConfirmed(json.readValue(conversation.getConfirmedJson(), AgentConditionsVO.class));
        if (includeTurns) {
            List<AgentTurn> turns = new ArrayList<>(mapper.turns(conversation.getId()));
            Collections.reverse(turns);
            for (AgentTurn turn : turns) {
                view.getTurns().add(turnView(turn));
            }
        }
        return view;
    }

    private AgentTurnVO turnView(AgentTurn turn) {
        AgentRunState snapshot = json.readValue(turn.getSnapshotJson(), AgentRunState.class);
        AgentTurnVO view = new AgentTurnVO();
        view.setId(turn.getId()); view.setRunId(turn.getRunId()); view.setRetryOf(turn.getRetryOf());
        view.setQuestion(turn.getQuestion()); view.setReleaseVersion(turn.getReleaseVersion());
        view.setStatus(turn.getStatus()); view.setDurationMs(turn.getDurationMs()); view.setCreatedAt(turn.getCreatedAt());
        view.setSqlResult(snapshot.getSqlResult()); view.setSchemaVersion(snapshot.getSchemaVersion()); view.setSqlAsOf(snapshot.getSqlAsOf());
        view.setSql(snapshot.getValidatedSql()==null ? null : snapshot.getValidatedSql().sql());
        view.setCalculation(snapshot.getSqlCandidate()==null ? null : snapshot.getSqlCandidate().getCalculation());
        view.setMessage(snapshot.getMessage()); view.setDashboard(snapshot.getDashboard());
        view.setConditions(json.convertValue(snapshot.getResolved(), AgentConditionsVO.class));
        view.setPendingFields(snapshot.getPendingFields()); view.setEvidence(snapshot.getEvidence()); view.setPath(snapshot.getPath());
        return view;
    }
}
