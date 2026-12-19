package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.entity.AgentTurn;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import com.commerce.dataagent.domain.vo.agent.*;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.domain.rule.agent.AgentFailureMessage;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import com.commerce.dataagent.security.KnowledgePermissions;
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
    // 历史读回与实时 Graph 保持相同的十进制精度。
    private final JsonMapper json = JsonMapper.builder()
            .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    public AgentConversationService(AgentConversationMapper mapper,AgentPersistenceService persistence,UnaryOperator<AgentRunState> graph,Clock clock) {
        this.mapper=mapper;this.persistence=persistence;this.graph=graph;this.clock=clock;
    }

    /** 会话入口：创建当前用户独立的问数上下文，保存初始条件及 METRIC/SQL 模式，不继承其他会话。 */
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
        conversation.setMode(mode);
        conversation.setOwnerId(owner);
        conversation.setInitialJson(json.writeValueAsString(AgentRoutingRules.copy(initial)));
        conversation.setConfirmedJson(conversation.getInitialJson());
        mapper.create(conversation);
        return view(requireOwned(conversation.getId(), owner), false);
    }

    /** 上下文读取：列出当前用户拥有的问数会话，不读取其他用户的上下文。 */
    public List<AgentConversationVO> list() {
        long owner = owner();
        List<AgentConversationVO> result = new ArrayList<>();
        for (AgentConversation conversation : mapper.list(owner)) {
            result.add(view(conversation, false));
        }
        return result;
    }

    /** 历史读取：校验会话归属后还原已保存轮次快照，不重新调用模型或执行查询。 */
    public AgentConversationVO detail(long id) {
        return view(requireOwned(id, owner()), true);
    }

    /** 提问入口：校验归属和问题后启动新一轮 Graph，本轮重新固定生效规则版本并追加历史。 */
    public AgentTurnVO ask(long id, AgentTurnRequest request) {
        long owner = owner();
        requireOwned(id, owner);
        String question = request == null ? null : request.getQuestion();
        validateQuestion(question);
        validateOptions(request);
        return run(id, owner, question.strip(), null, null, false, request);
    }

    /** 重试入口：沿原失败轮次的输入与条件追加重试结果；同一原轮的重复重试返回已有结果，且重新校验归属。 */
    public AgentTurnVO retry(long id, long turnId) {
        long owner = owner();
        requireOwned(id, owner);
        AgentTurn original = mapper.turn(id, turnId);
        if (original == null || !RouteDecision.RETRYABLE_FAILURE.name().equals(original.getStatus())) {
            throw AnalyticsFailure.invalid("只能重试当前会话中的失败轮次。");
        }
        AgentRunState previous = json.readValue(original.getSnapshotJson(), AgentRunState.class);
        // 试问权限可能已撤销，命中已有重试记录时也必须重新鉴权。
        if (previous.getTrial()) {
            KnowledgePermissions.requireAdmin();
        }
        AgentTurn already = mapper.retried(id, turnId);
        if (already != null) {
            return turnView(already);
        }
        previous.setTurnId(original.getId());
        String trialVersion = previous.getTrial() ? previous.getReleaseVersion() : null;
        return run(id, owner, original.getQuestion(), previous, trialVersion, previous.getTrial(), previous.getRequest());
    }

    /** 候选试问入口：管理员在独立试问会话中运行指定版本，不推进普通会话的已确认条件。 */
    public AgentTurnVO trial(String version, AgentTurnRequest request) {
        KnowledgePermissions.requireAdmin();
        validateQuestion(request == null ? null : request.getQuestion());
        validateOptions(request);
        AgentConversationVO conversation = start(new AgentStartRequest());
        return run(conversation.getId(), owner(), request.getQuestion().strip(), null, version, true, request);
    }

    /** 旧 SQL 试问 URL 兼容；新轮与正式问数使用同一 Graph。 */
    public AgentTurnVO trialSql(String version,AgentTurnRequest request) { return trial(version,request); }

    /** 单轮编排：取得会话执行权、恢复确认/草稿上下文和重试条件，再调用主图；结束时释放执行权。 */
    private AgentTurnVO run(long id, long owner, String question, AgentRunState previous, String version, boolean trial, AgentTurnRequest request) {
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
            state.setRequest(request==null ? new AgentTurnRequest() : json.readValue(json.writeValueAsString(request),AgentTurnRequest.class));
            state.getChatContext().setMessages(recentMessages(id));
            state.setConversationId(id); state.setRunId(token); state.setOwnerId(owner);
            state.setOwnerName(AnalyticsPermissions.requireOperator()); state.setQuestion(question);
            state.setStartedNanos(System.nanoTime()); state.setStartedAt(clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)); state.setTrial(trial); state.setReleaseVersion(version);
            state.setConfirmed(json.readValue(conversation.getConfirmedJson(), AgentConditions.class));
            state.setPendingFields(new ArrayList<>(java.util.Arrays.asList(
                    json.readValue(conversation.getPendingJson(), String[].class))));
            if (conversation.getDraftJson() != null) {
                if(json.readTree(conversation.getDraftJson()).has("conditions")) {
                    ConversationDraft draft=json.readValue(conversation.getDraftJson(),ConversationDraft.class);
                    state.setDraft(draft.getConditions());state.setPendingPreference(draft.getPreference());
                } else {state.setDraft(json.readValue(conversation.getDraftJson(), AgentConditions.class));}
            }
            if (previous != null) {
                state.setRetryOf(previous.getTurnId());
                state.setChatIntent(previous.getChatIntent());state.setOutputPreference(previous.getOutputPreference());
                state.setPendingPreference(previous.getPendingPreference());state.setRetryReleaseVersion(previous.getReleaseVersion());
                state.setSqlAsOf(previous.getSqlAsOf()==null ? previous.getStartedAt() : previous.getSqlAsOf());
                state.setConfirmed(previous.getConfirmed()); state.setDraft(previous.getDraft());
                state.setResolved(previous.getResolved());
                state.setPendingFields(previous.getPendingFields());
            }
            AgentRunState completed = graph.apply(state);
            return turnView(mapper.turn(id, completed.getTurnId()));
        } finally {
            mapper.release(id, token);
        }
    }

    /** 失败记录仍可在历史中查看，但不把其中的条件、异常或失败提示传给下一轮模型。 */
    private List<ChatMessage> recentMessages(long id) {
        List<AgentTurn> recent = new ArrayList<>(mapper.recentTurns(id));
        Collections.reverse(recent);
        List<ChatMessage> messages = new ArrayList<>();
        for (AgentTurn turn : recent) {
            if (RouteDecision.RETRYABLE_FAILURE.name().equals(turn.getStatus())) {
                continue;
            }
            AgentRunState snapshot = json.readValue(turn.getSnapshotJson(), AgentRunState.class);
            if (snapshot.getRoute() == RouteDecision.RETRYABLE_FAILURE || snapshot.getFailureCode() != null) {
                continue;
            }
            messages.add(message("user", turn.getQuestion()));
            AgentTurnVO answer = new AgentTurnVO();
            answer.setMessage(snapshot.getMessage());
            projectAnswer(snapshot, answer);
            if (answer.getMessage() != null) {
                messages.add(message("assistant", answer.getMessage()));
            }
        }
        return messages;
    }

    private ChatMessage message(String role, String text) {
        ChatMessage message = new ChatMessage();
        message.setRole(role);
        message.setContent(text.substring(0, Math.min(1000, text.length())));
        return message;
    }

    /** 身份上下文：把当前认证用户名解析为后台账号标识，拒绝缺失或失效的经营身份。 */
    private long owner() {
        String name = AnalyticsPermissions.requireOperator();
        Long owner = mapper.ownerId(name);
        if (owner == null) {
            throw new AccessDeniedException("经营身份已失效。");
        }
        return owner;
    }

    /** 归属校验：只返回当前用户拥有的会话，避免读取或修改他人的上下文。 */
    private AgentConversation requireOwned(long id, long owner) {
        AgentConversation conversation = mapper.owned(id, owner);
        if (conversation == null) {
            throw new AccessDeniedException("会话不存在或不属于当前用户。");
        }
        return conversation;
    }

    /** 入口校验：限定问题长度并拒绝空问题，不进行意图解析或路由。 */
    private void validateQuestion(String question) {
        if (question == null || question.isBlank() || question.length() > 1000) {
            throw AnalyticsFailure.invalid("请输入 1 至 1000 字的问题。");
        }
    }

    /** 响应组装：将持久化会话条件与可选的历史轮次转换为前端会话视图。 */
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

    /** 历史还原：从已保存的运行状态 JSON 组装轮次答案、证据和查询结果，不重跑 Graph。 */
    private AgentTurnVO turnView(AgentTurn turn) {
        AgentRunState snapshot = json.readValue(turn.getSnapshotJson(), AgentRunState.class);
        AgentTurnVO view = new AgentTurnVO();
        view.setId(turn.getId()); view.setRunId(turn.getRunId()); view.setRetryOf(turn.getRetryOf());
        view.setQuestion(turn.getQuestion()); view.setReleaseVersion(turn.getReleaseVersion());
        view.setStatus(turn.getStatus()); view.setDurationMs(turn.getDurationMs()); view.setCreatedAt(turn.getCreatedAt());
        view.setSchemaVersion(snapshot.getSchemaVersion());
        view.setSqlAsOf(snapshot.getSqlAsOf());
        view.setProtocolVersion(snapshot.getProtocolVersion());
        if (snapshot.getChatIntent() != null) {
            view.setIntent(snapshot.getChatIntent().getIntent());
            view.setAction(snapshot.getChatIntent().getAction());
        }
        view.setOutputPreference(snapshot.getOutputPreference());
        view.setMessage(snapshot.getMessage());
        view.setDashboard(snapshot.getDashboard());
        view.setConditions(json.convertValue(snapshot.getResolved(), AgentConditionsVO.class));
        view.setPendingFields(snapshot.getPendingFields());
        view.setEvidence(snapshot.getEvidence());
        view.setPath(snapshot.getPath());
        projectAnswer(snapshot, view);
        return view;
    }

    /** 即时、历史和幂等重试共用同一出口。旧轮无协议版本时沿用原展示行为。 */
    private void projectAnswer(AgentRunState snapshot, AgentTurnVO view) {
        boolean legacy = snapshot.getProtocolVersion() == null;
        if (!legacy) {
            view.setExecutionStatus(snapshot.getExecutionStatus());
        }
        OutputPreference preference = snapshot.getOutputPreference();
        boolean showSql = preference == null || preference.getReturnSql();
        boolean showResult = preference == null || preference.getReturnQueryResult();
        boolean queried = snapshot.getRoute() == RouteDecision.QUERY;
        boolean generated = snapshot.getRoute() == RouteDecision.SQL_GENERATED;
        if (showResult && (legacy || queried)) {
            view.setSqlResult(snapshot.getSqlResult());
            view.setComparisonResult(snapshot.getComparisonResult());
        }
        if (showSql && (legacy || queried || generated) && snapshot.getValidatedSql() != null) {
            view.setSql(snapshot.getValidatedSql().sql());
            view.setSqlParameters(snapshot.getValidatedSql().parameters());
            if (snapshot.getComparisonSql() != null) {
                view.setComparisonSql(snapshot.getComparisonSql().sql());
                view.setComparisonParameters(snapshot.getComparisonSql().parameters());
            }
            if (snapshot.getSqlCandidate() != null) {
                view.setCalculation(snapshot.getSqlCandidate().getCalculation());
            }
        }
        if (!legacy && snapshot.getRoute() == RouteDecision.RETRYABLE_FAILURE) {
            view.setEvidence(List.of());
            view.setMessage(AgentFailureMessage.forCode(snapshot.getFailureCode()));
        }
        if (!showSql) {
            view.setEvidence(List.of());
            if (queried) {
                view.setMessage("查询成功。");
            } else if (snapshot.getRoute() == RouteDecision.CLARIFY && !"规则已更新，请重新提问。".equals(snapshot.getMessage())) {
                view.setMessage("请补充或明确查询条件。");
            }
        }
    }

    private void validateOptions(AgentTurnRequest request) {
        try {new com.commerce.dataagent.domain.rule.agent.OutputPreferenceRules().validateRequest(request);}
        catch(IllegalArgumentException invalid){throw AnalyticsFailure.invalid("输出选项组合无效。");}
    }
}
