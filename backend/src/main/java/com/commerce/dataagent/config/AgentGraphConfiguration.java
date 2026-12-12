package com.commerce.dataagent.config;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.state.strategy.ReplaceStrategy;
import com.commerce.dataagent.domain.dto.agent.AgentRunState;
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

/** 七节点图以 JSON 值替换本轮状态，避免图快照共享可变对象或串轮。 */
@Configuration(proxyBeanMethods = false)
public class AgentGraphConfiguration {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Graph 装配：将七个节点服务编译为会话入口可调用的单轮执行函数。 */
    @Bean
    UnaryOperator<AgentRunState> commerceAgentGraph(LoadContextService load, RetrieveKnowledgeService retrieve,
            ParseIntentService parse, ValidateRouteService route, ExecuteQueryService execute,
            ComposeAnswerService compose, SaveTurnService save) throws Exception {
        CompiledGraph graph = compile(load::apply, retrieve::apply, parse::apply, route::apply,
                execute::apply, compose::apply, save::apply);
        return run -> invoke(graph, run);
    }

    /** Graph 路由编排：查询路线进入 executeQuery，其他路线直接组织答案，最后统一进入 saveTurn 保存轮次。 */
    public static CompiledGraph compile(Consumer<AgentRunState> load, Consumer<AgentRunState> retrieve,
                                        Consumer<AgentRunState> parse, Consumer<AgentRunState> route,
                                        Consumer<AgentRunState> execute, Consumer<AgentRunState> compose,
                                        Consumer<AgentRunState> save) throws Exception {
        StateGraph graph = new StateGraph("commerce-agent", () -> Map.of("run", new ReplaceStrategy()));
        add(graph, "loadContext", load);
        add(graph, "retrieveKnowledge", retrieve);
        add(graph, "parseIntent", parse);
        add(graph, "validateRoute", route);
        add(graph, "executeQuery", execute);
        add(graph, "composeAnswer", compose);
        add(graph, "saveTurn", save);
        graph.addEdge(StateGraph.START, "loadContext")
                .addEdge("loadContext", "retrieveKnowledge")
                .addEdge("retrieveKnowledge", "parseIntent")
                .addEdge("parseIntent", "validateRoute")
                .addConditionalEdges("validateRoute", edge_async(state -> {
                    AgentRunState run = decode(state.value("run", String.class).orElseThrow());
                    return run.getRoute() == RouteDecision.QUERY ? "query" : "answer";
                }), Map.of("query", "executeQuery", "answer", "composeAnswer"))
                .addEdge("executeQuery", "composeAnswer")
                .addEdge("composeAnswer", "saveTurn")
                .addEdge("saveTurn", StateGraph.END);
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
        return JSON.readValue(json, AgentRunState.class);
    }
}
