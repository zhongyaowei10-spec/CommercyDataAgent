package com.commerce.dataagent.config;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.state.strategy.ReplaceStrategy;
import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.dto.sql.SqlCandidate;
import com.commerce.dataagent.domain.dto.sql.ValidatedSql;
import com.commerce.dataagent.domain.rule.sql.SqlParameters;
import com.commerce.dataagent.domain.dto.agent.RouteDecision;
import java.util.Map;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;
import com.commerce.dataagent.service.agent.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.function.UnaryOperator;
import static com.alibaba.cloud.ai.graph.action.AsyncNodeAction.node_async;
import static com.alibaba.cloud.ai.graph.action.AsyncEdgeAction.edge_async;

/** 主图以 JSON 值替换本轮状态，避免图快照共享可变对象或串轮。 */
@Configuration(proxyBeanMethods = false)
public class AgentGraphConfiguration {
    // 通用 Object 结果单元格也必须保留金额精度，不能在图节点间转成 Double。
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    /** 统一入口主图；每条路线最终保存一次，委派和执行为可观察的独立节点。 */
    @Bean
    UnaryOperator<AgentRunState> commerceAgentGraph(LoadContextService load, RecognizeIntentService recognize,
            ResolveTaskService resolve, RetrieveKnowledgeService retrieve, DelegateSqlAgentService delegate,
            ExecuteRetrievalToolService tools, ValidateSqlService validate, PrepareSqlRepairService repair, ExecuteQueryService execute, ComposeAnswerService compose, SaveTurnService save) throws Exception {
        CompiledGraph graph=compile(load::apply,recognize::apply,resolve::apply,retrieve::apply,delegate::apply,tools::apply,validate::apply,repair::apply,execute::apply,compose::apply,save::apply);
        return run -> invoke(graph,run);
    }
    public static CompiledGraph compile(Consumer<AgentRunState> load,Consumer<AgentRunState> recognize,
            Consumer<AgentRunState> resolve,Consumer<AgentRunState> retrieve,Consumer<AgentRunState> delegate,
            Consumer<AgentRunState> tools, Consumer<AgentRunState> validate, Consumer<AgentRunState> repair, Consumer<AgentRunState> execute,Consumer<AgentRunState> compose,Consumer<AgentRunState> save) throws Exception {
        StateGraph graph=new StateGraph("commerce-chat-agent",()->Map.of("run",new ReplaceStrategy()));
        add(graph,"loadContext",load);
        add(graph,"recognizeIntent",recognize);
        add(graph,"resolveTask",resolve);
        add(graph,"retrieveKnowledge",retrieve);
        add(graph,"delegateSqlAgent",delegate);
        add(graph, "executeRetrievalTool", tools);
        add(graph,"validateSql",validate);
        add(graph,"prepareSqlRepair",repair);
        add(graph,"executeQuery",execute);
        add(graph,"composeAnswer",compose);
        add(graph,"saveTurn",save);
            graph.addEdge(StateGraph.START,"loadContext")
                .addEdge("loadContext","recognizeIntent")
                .addEdge("recognizeIntent","resolveTask")
            .addConditionalEdges("resolveTask",edge_async(state->{
                AgentRunState run=decode(state.value("run",String.class).orElseThrow());
                if(run.getRoute()==RouteDecision.EXPLAIN){return "explain";}
                if(run.getRoute()==RouteDecision.QUERY){return "sql";}
                return "answer";
            }),Map.of("explain","retrieveKnowledge","sql","delegateSqlAgent","answer","composeAnswer"))
            .addEdge("retrieveKnowledge","composeAnswer")
            .addConditionalEdges("delegateSqlAgent", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                return run.getSqlLoopState().getNextStep().name();
            }), Map.of("TOOL", "executeRetrievalTool", "VALIDATE", "validateSql", "ANSWER", "composeAnswer"))
            .addConditionalEdges("executeRetrievalTool", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                return run.getSqlLoopState().getPhase() == com.commerce.dataagent.domain.dto.sql.SqlLoopState.Phase.AFTER_TOOL
                        && run.getFailureCode() == null && run.getRoute() == RouteDecision.QUERY ? "resume" : "answer";
            }), Map.of("resume", "delegateSqlAgent", "answer", "composeAnswer"))
            .addConditionalEdges("validateSql",edge_async(state->{
                AgentRunState run=decode(state.value("run",String.class).orElseThrow());
                return run.getSqlLoopState().getNextStep().name();
            }), Map.of("EXECUTE", "executeQuery", "REPAIR", "prepareSqlRepair", "ANSWER", "composeAnswer"))
            .addConditionalEdges("prepareSqlRepair", edge_async(state -> {
                AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                return run.getFailureCode() == null && run.getSqlLoopState().getPreviousCandidate() != null ? "resume" : "answer";
            }), Map.of("resume", "delegateSqlAgent", "answer", "composeAnswer"))
            .addEdge("executeQuery","composeAnswer").addEdge("composeAnswer","saveTurn").addEdge("saveTurn",StateGraph.END);
        return graph.compile();
    }

    /** 节点状态适配：读取 JSON 运行状态、记录节点路径并执行节点后回写 JSON；仅传递图内状态，不写数据库。 */
    private static void add(StateGraph graph, String name, Consumer<AgentRunState> node) throws Exception {
        graph.addNode(name, node_async(state -> {
            AgentRunState run = decode(state.value("run", String.class).orElseThrow());
            run.getPath().add(name);
            node.accept(run);
            return Map.of("run", JSON.writeValueAsString(run));
        }));
    }

    /** Graph 执行入口：把本轮状态编码为图输入，运行图并还原最终状态，隔离不同轮次的可变对象。 */
    public static AgentRunState invoke(CompiledGraph graph, AgentRunState run) {
        return decode(graph.invoke(Map.of("run", JSON.writeValueAsString(run))).orElseThrow()
                .value("run", String.class).orElseThrow());
    }

    /** 图内上下文还原：将状态 JSON 转换为本轮对象，不读取历史会话或执行持久化。 */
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
                checked.schema(), checked.outputs());
    }
}
