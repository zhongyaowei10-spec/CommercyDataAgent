package com.commerce.dataagent.config;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.state.strategy.ReplaceStrategy;
import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.dto.agent.RouteDecision;
import com.commerce.dataagent.domain.dto.sql.SqlCandidate;
import com.commerce.dataagent.domain.dto.sql.SqlLoopState;
import com.commerce.dataagent.domain.dto.sql.ValidatedSql;
import com.commerce.dataagent.domain.rule.observability.ObservationIdRules;
import com.commerce.dataagent.domain.rule.sql.SqlParameters;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;
import com.commerce.dataagent.service.agent.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.function.UnaryOperator;
import static com.alibaba.cloud.ai.graph.action.AsyncNodeAction.node_async;
import static com.alibaba.cloud.ai.graph.action.AsyncEdgeAction.edge_async;

/** 主图以 JSON 值替换本轮状态，避免图快照共享可变对象或串轮；外层包装只读观测元数据。 */
@Configuration(proxyBeanMethods = false)
public class AgentGraphConfiguration {
    // 通用 Object 结果单元格也必须保留金额精度，不能在图节点间转成 Double。
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    /** 统一入口主图；每条路线最终保存一次，委派和执行为可观察的独立节点。 */
    @Bean
    UnaryOperator<AgentRunState> commerceAgentGraph(LoadContextService load, RecognizeIntentService recognize,
            ResolveTaskService resolve, RetrieveKnowledgeService retrieve, DelegateSqlAgentService delegate,
            ExecuteRetrievalToolService tools, ValidateSqlService validate, PrepareSqlRepairService repair,
            ExecuteQueryService execute, ComposeAnswerService compose, SaveTurnService save,
            ObservationRecorder recorder) throws Exception {
        CompiledGraph graph = compile(load::apply, recognize::apply, resolve::apply, retrieve::apply,
                delegate::apply, tools::apply, validate::apply, repair::apply, execute::apply,
                compose::apply, save::apply, recorder);
        return run -> invoke(graph, run, recorder);
    }

    public static CompiledGraph compile(Consumer<AgentRunState> load, Consumer<AgentRunState> recognize,
            Consumer<AgentRunState> resolve, Consumer<AgentRunState> retrieve, Consumer<AgentRunState> delegate,
            Consumer<AgentRunState> tools, Consumer<AgentRunState> validate, Consumer<AgentRunState> repair,
            Consumer<AgentRunState> execute, Consumer<AgentRunState> compose, Consumer<AgentRunState> save) throws Exception {
        return compile(load, recognize, resolve, retrieve, delegate, tools, validate, repair, execute, compose, save, null);
    }

    public static CompiledGraph compile(Consumer<AgentRunState> load, Consumer<AgentRunState> recognize,
            Consumer<AgentRunState> resolve, Consumer<AgentRunState> retrieve, Consumer<AgentRunState> delegate,
            Consumer<AgentRunState> tools, Consumer<AgentRunState> validate, Consumer<AgentRunState> repair,
            Consumer<AgentRunState> execute, Consumer<AgentRunState> compose, Consumer<AgentRunState> save,
            ObservationRecorder recorder) throws Exception {
        StateGraph graph = new StateGraph("commerce-chat-agent", () -> Map.of("run", new ReplaceStrategy()));
        add(graph, "loadContext", load, recorder);
        add(graph, "recognizeIntent", recognize, recorder);
        add(graph, "resolveTask", resolve, recorder);
        add(graph, "retrieveKnowledge", retrieve, recorder);
        add(graph, "delegateSqlAgent", delegate, recorder);
        add(graph, "executeRetrievalTool", tools, recorder);
        add(graph, "validateSql", validate, recorder);
        add(graph, "prepareSqlRepair", repair, recorder);
        add(graph, "executeQuery", execute, recorder);
        add(graph, "composeAnswer", compose, recorder);
        add(graph, "saveTurn", save, recorder);
        graph.addEdge(StateGraph.START, "loadContext")
                .addEdge("loadContext", "recognizeIntent")
                .addEdge("recognizeIntent", "resolveTask")
            .addConditionalEdges("resolveTask", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                String decision = branch(run.getRoute() == RouteDecision.EXPLAIN ? "explain"
                        : run.getRoute() == RouteDecision.QUERY ? "sql" : "answer");
                recordBranch(recorder, "resolveTask", "commerce.route", decision);
                return decision;
            }), Map.of("explain", "retrieveKnowledge", "sql", "delegateSqlAgent", "answer", "composeAnswer"))
            .addEdge("retrieveKnowledge", "composeAnswer")
            .addConditionalEdges("delegateSqlAgent", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                String decision = branch(run.getSqlLoopState().getNextStep().name());
                recordBranch(recorder, "delegateSqlAgent", "commerce.status", decision);
                return decision;
            }), Map.of("TOOL", "executeRetrievalTool", "VALIDATE", "validateSql", "ANSWER", "composeAnswer"))
            .addConditionalEdges("executeRetrievalTool", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                String decision = branch(run.getSqlLoopState().getPhase() == SqlLoopState.Phase.AFTER_TOOL
                        && run.getFailureCode() == null && run.getRoute() == RouteDecision.QUERY ? "resume" : "answer");
                recordBranch(recorder, "executeRetrievalTool", "commerce.status", decision);
                return decision;
            }), Map.of("resume", "delegateSqlAgent", "answer", "composeAnswer"))
            .addConditionalEdges("validateSql", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                String decision = branch(run.getSqlLoopState().getNextStep().name());
                recordBranch(recorder, "validateSql", "commerce.status", decision);
                return decision;
            }), Map.of("EXECUTE", "executeQuery", "REPAIR", "prepareSqlRepair", "ANSWER", "composeAnswer"))
            .addConditionalEdges("prepareSqlRepair", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                String decision = branch(run.getFailureCode() == null && run.getSqlLoopState().getPreviousCandidate() != null
                        ? "resume" : "answer");
                recordBranch(recorder, "prepareSqlRepair", "commerce.status", decision);
                return decision;
            }), Map.of("resume", "delegateSqlAgent", "answer", "composeAnswer"))
            .addEdge("executeQuery", "composeAnswer").addEdge("composeAnswer", "saveTurn").addEdge("saveTurn", StateGraph.END);
        return graph.compile();
    }

    /** 节点状态适配：读取 JSON 运行状态、记录节点路径并执行节点后回写 JSON；仅传递图内状态，不写数据库。 */
    private static void add(StateGraph graph, String name, Consumer<AgentRunState> node,
            ObservationRecorder recorder) throws Exception {
        graph.addNode(name, node_async(state -> {
            AgentRunState run = decode(state.value("run", String.class).orElseThrow());
            run.getPath().add(name);
            if (recorder == null) {
                node.accept(run);
                return Map.of("run", JSON.writeValueAsString(run));
            }
            int index = recorder.nextInvocationIndex(name);
            Map<String, Object> attributes = nodeAttributes(name, run, index);
            ObservationRecorder.SpanHandle span = recorder.start("graph." + name, "INTERNAL", attributes);
            try {
                node.accept(run);
                span.setOutcome(run.getFailureCode() == null ? "COMPLETED" : "REJECTED");
                if (run.getFailureCode() != null && ObservationIdRules.validId(run.getFailureCode())) {
                    span.setErrorCode(run.getFailureCode());
                }
            } catch (RuntimeException failure) {
                span.markError("NODE_EXECUTION_FAILED");
                throw failure;
            } finally {
                span.close();
            }
            return Map.of("run", JSON.writeValueAsString(run));
        }));
    }

    private static Map<String, Object> nodeAttributes(String name, AgentRunState run, int index) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("commerce.node.name", name);
        attributes.put("commerce.node.invocation_index", index);
        attributes.put("commerce.agent_run.id", run.getRunId());
        attributes.put("commerce.conversation.id", Long.toString(run.getConversationId()));
        SqlLoopState loop = run.getSqlLoopState();
        switch (name) {
            case "loadContext" -> {
                attributes.put("commerce.outcome", run.getFailureCode() == null ? "LOADED" : "FAILED");
                attributes.put("commerce.release.version", run.getReleaseVersion());
                if (run.getRetryOf() != null) {
                    attributes.put("commerce.retry_of", Long.toString(run.getRetryOf()));
                }
            }
            case "recognizeIntent" -> {
                attributes.put("commerce.status", run.getChatIntent() == null ? "NONE"
                        : String.valueOf(run.getChatIntent().getIntent()));
                attributes.put("commerce.route", run.getOutputPreference() == null ? "NONE"
                        : String.valueOf(run.getOutputPreference()));
            }
            case "resolveTask" -> {
                attributes.put("commerce.route", String.valueOf(run.getRoute()));
                attributes.put("commerce.reason.code", run.getFailureCode());
            }
            case "retrieveKnowledge" -> {
                attributes.put("commerce.retrieval.source", run.getExactMetric() == null ? "VECTOR" : "EXACT");
                attributes.put("commerce.result.count", run.getEvidence().size());
                attributes.put("commerce.release.version", run.getReleaseVersion());
            }
            case "delegateSqlAgent" -> {
                attributes.put("commerce.phase", loop.getPhase().name());
                attributes.put("commerce.status", loop.getNextStep().name());
                attributes.put("commerce.model.call_count", loop.getModelCallCount());
            }
            case "executeRetrievalTool" -> {
                attributes.put("commerce.tool.call_count", loop.getToolCallCount());
                attributes.put("commerce.tool.round_count", loop.getToolRoundCount());
            }
            case "validateSql" -> {
                attributes.put("commerce.reason.code", loop.getLastValidationCode());
                attributes.put("commerce.status", loop.getNextStep().name());
            }
            case "prepareSqlRepair" -> {
                attributes.put("commerce.repair.count", loop.getRepairCount());
                attributes.put("commerce.status", loop.getNextStep().name());
            }
            case "executeQuery" -> {
                attributes.put("commerce.status", String.valueOf(run.getExecutionStatus()));
                attributes.put("commerce.row.count", run.getSqlResult() == null ? 0 : run.getSqlResult().rows().size());
                attributes.put("commerce.truncated", run.getSqlResult() != null && run.getSqlResult().truncated());
            }
            case "composeAnswer" -> {
                attributes.put("commerce.status", String.valueOf(run.getExecutionStatus()));
                attributes.put("commerce.outcome", run.getFailureCode() == null ? "COMPOSED" : "REJECTED");
            }
            case "saveTurn" -> {
                attributes.put("commerce.turn.id", run.getTurnId() == null ? null : Long.toString(run.getTurnId()));
                attributes.put("commerce.outcome", run.getTurnId() == null ? "FAILED" : "SAVED");
            }
            default -> {
            }
        }
        return attributes;
    }

    private static String branch(String decision) {
        return ObservationIdRules.validId(decision) ? decision : "UNKNOWN";
    }

    private static void recordBranch(ObservationRecorder recorder, String from, String key, String decision) {
        if (recorder != null) {
            recorder.event("branch.decision", Map.of("commerce.node.name", from, key, decision));
        }
    }

    /** Graph 执行入口：把本轮状态编码为图输入，运行图并还原最终状态，隔离不同轮次的可变对象。 */
    public static AgentRunState invoke(CompiledGraph graph, AgentRunState run) {
        return invoke(graph, run, null);
    }

    public static AgentRunState invoke(CompiledGraph graph, AgentRunState run, ObservationRecorder recorder) {
        if (recorder == null) {
            return decode(graph.invoke(Map.of("run", JSON.writeValueAsString(run))).orElseThrow()
                    .value("run", String.class).orElseThrow());
        }
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("commerce.agent_run.id", run.getRunId());
        attributes.put("commerce.conversation.id", Long.toString(run.getConversationId()));
        ObservationRecorder.SpanHandle span = recorder.start("graph.turn", "INTERNAL", attributes);
        try {
            AgentRunState result = decode(graph.invoke(Map.of("run", JSON.writeValueAsString(run))).orElseThrow()
                    .value("run", String.class).orElseThrow());
            span.setOutcome(result.getFailureCode() == null ? "COMPLETED" : "REJECTED");
            return result;
        } catch (RuntimeException failure) {
            span.markError("GRAPH_EXECUTION_FAILED");
            throw failure;
        } finally {
            span.close();
        }
    }

    private static AgentRunState decode(String json) {
        AgentRunState run = JSON.readValue(json, AgentRunState.class);
        // JSON 的 List<Object> 不区分 LONG、DECIMAL 和 INSTANT，按同一份已校验候选还原。
        SqlCandidate candidate = run.getSqlCandidate();
        if (candidate != null && run.getValidatedSql() != null) {
            run.setValidatedSql(restoreBindings(run.getValidatedSql(), candidate));
            if (run.getComparisonSql() != null) {
                run.setComparisonSql(restoreBindings(run.getComparisonSql(), candidate.getComparison()));
            }
        }
        return run;
    }

    private static ValidatedSql restoreBindings(ValidatedSql checked, SqlCandidate candidate) {
        return new ValidatedSql(checked.sql(), SqlParameters.bind(candidate.getParameters()),
                checked.schema(), checked.outputs(), checked.database(), checked.dialect(), checked.queryContractVersion());
    }
}
