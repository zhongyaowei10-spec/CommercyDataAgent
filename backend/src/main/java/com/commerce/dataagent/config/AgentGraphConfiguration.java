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

    @Bean
    UnaryOperator<AgentRunState> commerceAgentGraph(LoadContextService load, RetrieveKnowledgeService retrieve,
            ParseIntentService parse, ValidateRouteService route, ExecuteQueryService execute,
            ComposeAnswerService compose, SaveTurnService save) throws Exception {
        CompiledGraph graph = compile(load::apply, retrieve::apply, parse::apply, route::apply,
                execute::apply, compose::apply, save::apply);
        return run -> invoke(graph, run);
    }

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

    private static void add(StateGraph graph, String name, Consumer<AgentRunState> node) throws Exception {
        graph.addNode(name, node_async(state -> {
            AgentRunState run = decode(state.value("run", String.class).orElseThrow());
            run.getPath().add(name);
            node.accept(run);
            return Map.of("run", JSON.writeValueAsString(run));
        }));
    }

    public static AgentRunState invoke(CompiledGraph graph, AgentRunState run) {
        return decode(graph.invoke(Map.of("run", JSON.writeValueAsString(run))).orElseThrow()
                .value("run", String.class).orElseThrow());
    }

    private static AgentRunState decode(String json) {
        return JSON.readValue(json, AgentRunState.class);
    }
}
