package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.integration.SqlDeadline;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.rule.agent.AgentRunTiming;
import com.commerce.dataagent.domain.rule.sql.SqlToolPolicy;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import org.springframework.beans.factory.annotation.Autowired;
import com.commerce.dataagent.security.AnalyticsPermissions;
import com.commerce.dataagent.security.KnowledgePermissions;
import com.commerce.dataagent.service.sql.SqlCatalogService;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;
import java.time.Clock;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** 主图唯一的补查入口。先审核整批，所有请求成功后才提交可见增量。 */
@Service
public class ExecuteRetrievalToolService {
    private final SqlKnowledgeService knowledge;
    private final SqlCatalogService catalogs;
    private final AgentConversationMapper conversations;
    private final Clock clock;
    private final ObservationRecorder recorder;

    public ExecuteRetrievalToolService(SqlKnowledgeService knowledge, SqlCatalogService catalogs,
                                       AgentConversationMapper conversations, Clock clock) {
        this(knowledge, catalogs, conversations, clock, null);
    }

    @Autowired
    public ExecuteRetrievalToolService(SqlKnowledgeService knowledge, SqlCatalogService catalogs,
                                       AgentConversationMapper conversations, Clock clock,
                                       ObservationRecorder recorder) {
        this.knowledge = knowledge;
        this.catalogs = catalogs;
        this.conversations = conversations;
        this.clock = clock;
        this.recorder = recorder;
    }

    public void apply(AgentRunState run) {
        SqlLoopState loop = run.getSqlLoopState();
        SqlToolState state = run.getSqlToolState();
        loop.setNextStep(SqlLoopState.NextStep.ANSWER);
        List<SqlToolRequest> requests = state.getPendingToolCalls();
        state.setPendingToolCalls(List.of());
        recordReview(requests, "REQUESTED");
        if (!hasBudget(run)) {
            stop(run, "BUDGET_EXHAUSTED");
            return;
        }
        Set<String> keys;
        try {
            keys = SqlToolPolicy.review(requests, run.getSqlCatalog(), loop, state.getRequestedKeys());
            recordReview(requests, "ALLOW");
        } catch (IllegalArgumentException rejected) {
            recordReview(requests, "REJECT");
            stop(run, "TOOL_REJECTED");
            return;
        }
        try (SqlDeadline ignored = SqlDeadline.open(toolBudget(run))) {
            SqlRetrievalBatch batch = new SqlRetrievalBatch(state.getInitialInput());
            for (SqlToolRequest request : requests) {
                if (!authorized(run)) {
                    stop(run, "TOOL_REJECTED");
                    return;
                }
                if (!hasBudget(run)) {
                    stop(run, "BUDGET_EXHAUSTED");
                    return;
                }
                if (loop.getToolRoundCount() == 0) {
                    loop.setToolRoundCount(1);
                    state.getRequestedKeys().addAll(keys);
                }
                dispatch(run, batch, request);
                if (!hasBudget(run)) {
                    stop(run, "BUDGET_EXHAUSTED");
                    return;
                }
            }
            if (!authorized(run)) {
                stop(run, "TOOL_REJECTED");
                return;
            }
            if (!hasBudget(run)) {
                stop(run, "BUDGET_EXHAUSTED");
                return;
            }
            if (batch.exceedsScope()) {
                loop.setTerminationReason("TOOL_SCOPE_EXCEEDED");
                run.setPendingFields(List.of("scope"));
                run.setRoute(RouteDecision.CLARIFY);
                run.setMessage("请缩小查询范围。");
                return;
            }
            if (!batch.hasChanges()) {
                stop(run, "TOOL_NO_NEW_EVIDENCE");
                return;
            }
            batch.commit(state, knowledge);
            loop.setPhase(SqlLoopState.Phase.AFTER_TOOL);
        } catch (SqlDeadline.Expired expired) {
            stop(run, "BUDGET_EXHAUSTED");
        } catch (AccessDeniedException forbidden) {
            stop(run, "TOOL_REJECTED");
        } catch (RuntimeException unavailable) {
            stop(run, hasBudget(run) ? "RETRIEVAL_UNAVAILABLE" : "BUDGET_EXHAUSTED");
        }
    }

    private void dispatch(AgentRunState run, SqlRetrievalBatch batch, SqlToolRequest request) {
        SqlLoopState loop = run.getSqlLoopState();
        long start = System.nanoTime();
        int added = 0;
        String status = "FAILED";
        loop.setToolCallCount(loop.getToolCallCount() + 1);
        String toolName = whitelistedTool(request.name());
        ObservationRecorder.SpanHandle span = recorder == null ? null : recorder.start(
                "tool." + toolName, "INTERNAL",
                Map.of("commerce.retrieval.source", "TOOL",
                        "commerce.retrieval.domain", "SCHEMA".equals(toolName) ? "SCHEMA" : "BUSINESS",
                        "commerce.outcome", "FAILED"));
        if (span != null) {
            span.setAttribute("commerce.space.id", "SCHEMA".equals(toolName)
                    ? run.getSqlTask().getSchemaSpaceId() : run.getSqlTask().getBusinessSpaceId());
            span.setAttribute("commerce.release.version", run.getReleaseVersion());
            span.setAttribute("commerce.schema.version", run.getSchemaVersion());
        }
        try {
            switch (request.name()) {
                case SqlToolRequest.BUSINESS:
                    knowledge.verifySpace(run.getSqlTask().getBusinessSpaceId());
                    List<KnowledgeEntry> entries;
                    if (run.getEvaluationContext() == null) {
                        entries = knowledge.searchBusinessKnowledge(run.getReleaseVersion(), request.arguments());
                    } else {
                        entries = knowledge.searchBusinessKnowledge(run.getReleaseVersion(), request.arguments(), run.getEvaluationContext());
                    }
                    added = batch.addKnowledge(request, entries);
                    break;
                case SqlToolRequest.SCHEMA:
                    SqlCatalogSnapshot extra = catalogs.describeAuthorizedSchema(run.getSqlCatalog(), request.arguments());
                    if (run.getEvaluationContext() != null) {
                        List<KnowledgeEntry> definitions = new ArrayList<>();
                        for (Map.Entry<String, Set<String>> table : extra.tables().entrySet()) {
                            definitions.add(new KnowledgeEntry("TABLE-" + table.getKey(), "TABLE_DEFINITION", table.getKey(),
                                    table.getValue().toString(), table.getKey(), null, true));
                        }
                        com.commerce.dataagent.domain.rule.evaluation.EvaluationEvidenceRecorder.entries(
                                run.getEvaluationContext(), "SCHEMA", "TOOL", "AUTHORIZED_SCHEMA",
                                run.getQuestion(), run.getEvaluationContext().getTopK(), run.getSchemaVersion(), definitions);
                    }
                    added = batch.addSchema(request, extra, run.getSqlCatalog(), catalogs);
                    break;
                default:
                    throw new IllegalStateException("未经审核的工具。");
            }
            status = added == 0 ? "EMPTY" : "OK";
        } finally {
            long elapsed = (System.nanoTime() - start) / 1_000_000L;
            run.getSqlToolState().getToolCallRecords().add(new SqlToolState.Call(request.name(), status, elapsed, added));
            if (span != null) {
                span.setAttribute("commerce.result.count", added);
                span.setOutcome(status);
                if ("FAILED".equals(status)) {
                    span.markError("RETRIEVAL_UNAVAILABLE");
                }
                span.close();
            }
        }
    }

    private static String whitelistedTool(String name) {
        if (SqlToolRequest.BUSINESS.equals(name)) {
            return "BUSINESS";
        }
        if (SqlToolRequest.SCHEMA.equals(name)) {
            return "SCHEMA";
        }
        return "UNKNOWN";
    }

    private void recordReview(List<SqlToolRequest> requests, String outcome) {
        if (recorder == null || requests == null) {
            return;
        }
        int business = 0;
        int schema = 0;
        int unknown = 0;
        for (SqlToolRequest request : requests) {
            String name = whitelistedTool(request == null ? null : request.name());
            if ("BUSINESS".equals(name)) {
                business++;
            } else if ("SCHEMA".equals(name)) {
                schema++;
            } else {
                unknown++;
            }
        }
        recorder.event("tool.review", Map.of("commerce.outcome", outcome,
                "commerce.tool.call_count", business + schema,
                "commerce.result.count", unknown));
    }

    private boolean authorized(AgentRunState run) {
        if (run.getTrial()) {
            KnowledgePermissions.requireAdmin();
        }
        SqlCatalogSnapshot catalog = run.getSqlCatalog();
        SqlAgentTask task = run.getSqlTask();
        if (!AnalyticsPermissions.requireOperator().equals(run.getOwnerName())
                || !catalog.ruleVersion().equals(run.getReleaseVersion()) || !catalog.version().equals(run.getSchemaVersion())
                || !catalog.ruleVersion().equals(task.getReleaseVersion()) || !catalog.version().equals(task.getSchemaVersion())
                || !catalog.equals(task.getCatalog()) || !task.getRunId().equals(run.getRunId())
                || !task.getAsOf().equals(run.getSqlAsOf())) {
            return false;
        }
        Long owner = conversations.ownerId(run.getOwnerName());
        if (owner == null || owner.longValue() != run.getOwnerId()) {
            return false;
        }
        AgentConversation conversation = conversations.owned(run.getConversationId(), run.getOwnerId());
        return conversation != null && run.getRunId().equals(conversation.getRunToken());
    }

    private boolean hasBudget(AgentRunState run) {
        return toolBudget(run) > 0;
    }

    private long toolBudget(AgentRunState run) {
        int queries = 0;
        if (run.getOutputPreference().getReturnQueryResult()) {
            queries = run.getResolved().getCompare() ? 2 : 1;
        }
        // 给回流模型和收尾各保留一秒，执行阶段每条查询另留五秒。
        return com.commerce.dataagent.domain.rule.sql.SqlLoopPolicy.toolBudget(
                AgentRunTiming.elapsedMillis(run, clock), queries);
    }

    private void stop(AgentRunState run, String code) {
        if (recorder != null) {
            recorder.event("tool.terminated", Map.of("commerce.reason.code", code,
                    "commerce.outcome", "REJECTED",
                    "commerce.repair.count", run.getSqlLoopState().getRepairCount()));
        }
        run.getSqlLoopState().setTerminationReason(code);
        run.setFailureCode(code);
        run.setRoute(RouteDecision.RETRYABLE_FAILURE);
        run.setMessage("未能补充本轮查询所需的信息，请重试。");
    }

    /** 每批一个局部对象，按模型实际可见内容去重，失败时直接丢弃。 */
    static final class SqlRetrievalBatch {
        private final SqlModelInput initial;
        private final List<KnowledgeEntry> retained;
        private final List<KnowledgeEntry> additions = new ArrayList<>();
        private final List<SqlToolState.Result> results = new ArrayList<>();
        private SqlCatalogSnapshot merged;
        private boolean exceedsScope;

        SqlRetrievalBatch(SqlModelInput initial) {
            this.initial = initial;
            retained = new ArrayList<>(initial.knowledge());
        }

        int addKnowledge(SqlToolRequest request, List<KnowledgeEntry> entries) {
            Set<String> seen = new HashSet<>();
            for (KnowledgeEntry entry : retained) {
                seen.add(entry.getEntryId());
            }
            List<String> ids = new ArrayList<>();
            for (KnowledgeEntry entry : entries) {
                if (seen.contains(entry.getEntryId())) {
                    continue;
                }
                seen.add(entry.getEntryId());
                if (retained.size() + additions.size() >= 24 && !removeOptionalDocument()) {
                    exceedsScope = true;
                    break;
                }
                additions.add(entry);
                ids.add(entry.getEntryId());
            }
            return record(request, ids, List.of());
        }

        // 只淘汰排名靠后的非必需问法和别名，保留口径、字段与关联证据。
        private boolean removeOptionalDocument() {
            for (int i = retained.size() - 1; i >= 0; i--) {
                String type = retained.get(i).getKnowledgeType();
                if ("QUESTION_EXAMPLE".equals(type) || "BUSINESS_ALIAS".equals(type)) {
                    retained.remove(i);
                    return true;
                }
            }
            return false;
        }

        int addSchema(SqlToolRequest request, SqlCatalogSnapshot extra, SqlCatalogSnapshot full,
                      SqlCatalogService catalogs) {
            Map<String, Set<String>> selected = new LinkedHashMap<>();
            for (Map.Entry<String, Set<String>> table : initial.catalog().tables().entrySet()) {
                selected.put(table.getKey(), new LinkedHashSet<>(table.getValue()));
            }
            List<String> refs = new ArrayList<>();
            for (Map.Entry<String, Set<String>> table : extra.tables().entrySet()) {
                Set<String> columns = selected.computeIfAbsent(table.getKey(), ignored -> new LinkedHashSet<>());
                for (String column : table.getValue()) {
                    if (!columns.contains(column)) {
                        columns.add(column);
                        refs.add(table.getKey() + "." + column);
                    }
                }
            }
            int count = 0;
            for (Set<String> columns : selected.values()) {
                count += columns.size();
            }
            if (selected.size() > 12 || count > 150) {
                exceedsScope = true;
            } else {
                SqlCatalogSnapshot projected = catalogs.project(full, selected);
                for (SqlRelation relation : projected.relations()) {
                    if (!initial.catalog().relations().contains(relation)) {
                        refs.add(relation.sourceTable() + relation.sourceColumns() + "->"
                                + relation.targetTable() + relation.targetColumns());
                    }
                }
                if (!refs.isEmpty()) {
                    merged = projected;
                }
            }
            return record(request, List.of(), refs);
        }

        private int record(SqlToolRequest request, List<String> ids, List<String> refs) {
            int count = ids.size() + refs.size();
            results.add(new SqlToolState.Result(request.requestId(), request.name(), count == 0 ? "EMPTY" : "OK",
                    ids, refs, count));
            return count;
        }

        boolean exceedsScope() {
            return exceedsScope;
        }

        boolean hasChanges() {
            return merged != null || !additions.isEmpty();
        }

        void commit(SqlToolState state, SqlKnowledgeService knowledge) {
            Map<String, AgentEvidenceVO> evidence = new LinkedHashMap<>();
            for (AgentEvidenceVO item : state.getEvidence()) {
                evidence.put(item.getEntryId(), item);
            }
            for (KnowledgeEntry entry : initial.knowledge()) {
                if (!retained.contains(entry)) {
                    evidence.remove(entry.getEntryId());
                }
            }
            for (KnowledgeEntry entry : additions) {
                evidence.put(entry.getEntryId(), knowledge.evidence(entry, initial.task().getReleaseVersion(), "SQL_TOOL"));
            }
            state.setInitialInput(new SqlModelInput(initial.protocolVersion(), initial.task(), initial.catalog(),
                    initial.rules(), retained, initial.coverage(), initial.remainingMillis(), initial.phase(),
                    initial.allowedTools(), initial.toolResults(), initial.repairContext()));
            state.setEvidence(new ArrayList<>(evidence.values()));
            state.setAdditionalEvidence(additions);
            state.setAdditionalCatalog(merged);
            state.setToolResults(results);
        }
    }
}
