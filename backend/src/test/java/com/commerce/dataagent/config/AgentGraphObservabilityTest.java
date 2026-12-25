package com.commerce.dataagent.config;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.dto.agent.RouteDecision;
import com.commerce.dataagent.domain.dto.sql.SqlLoopState;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 11 个真实节点与条件边的观测：路径、序号、父子层次与异步 finally 结束。 */
class AgentGraphObservabilityTest {

    private final ObservationContext context = new ObservationContext(Set.of());
    private final ObservationRecorder recorder = new ObservationRecorder(context);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void chatRouteRecordsOnlyActualNodesWithSharedTraceAndParent() throws Exception {
        CompiledGraph graph = compileRoutes();
        AgentRunState run = state(RouteDecision.CHAT, SqlLoopState.NextStep.ANSWER);

        AgentRunState completed = execute(graph, run);

        assertThat(completed.getPath()).containsExactly(
                "loadContext", "recognizeIntent", "resolveTask", "composeAnswer", "saveTurn");
        List<ObservationRecorder.ObservationSpan> nodeSpans = recorder.spans().stream()
                .filter(span -> span.name().startsWith("graph.") && !span.name().equals("graph.turn"))
                .toList();
        assertThat(nodeSpans).extracting(ObservationRecorder.ObservationSpan::name)
                .containsExactly("graph.loadContext", "graph.recognizeIntent", "graph.resolveTask",
                        "graph.composeAnswer", "graph.saveTurn");
        String turnSpanId = recorder.spans().stream()
                .filter(span -> span.name().equals("graph.turn")).findFirst().orElseThrow().spanId();
        assertThat(nodeSpans).allSatisfy(span -> {
            assertThat(span.traceId()).isEqualTo(nodeSpans.get(0).traceId());
            assertThat(span.parentSpanId()).isEqualTo(turnSpanId);
            assertThat(span.status()).isEqualTo("OK");
            assertThat(span.attributes()).containsEntry("commerce.conversation.id", "42");
        });
        assertThat(recorder.spans().stream().filter(span -> span.name().equals("branch.decision")).count())
                .isGreaterThanOrEqualTo(1);
        assertThat(context.current()).isNull();
    }

    @Test
    void queryRouteWithToolLoopGivesRepeatedNodeIndependentSpansAndIndexes() throws Exception {
        CompiledGraph graph = compileRoutes();
        AgentRunState run = state(RouteDecision.QUERY, SqlLoopState.NextStep.TOOL);
        run.getSqlLoopState().setPhase(SqlLoopState.Phase.INITIAL);

        AgentRunState completed = execute(graph, run);

        assertThat(completed.getPath()).contains("delegateSqlAgent", "executeRetrievalTool",
                "validateSql", "executeQuery");
        List<ObservationRecorder.ObservationSpan> delegateSpans = recorder.spans().stream()
                .filter(span -> span.name().equals("graph.delegateSqlAgent")).toList();
        assertThat(delegateSpans).hasSize(2);
        assertThat(delegateSpans.get(0).spanId()).isNotEqualTo(delegateSpans.get(1).spanId());
        assertThat(delegateSpans.get(0).attributes().get("commerce.node.invocation_index")).isEqualTo(1);
        assertThat(delegateSpans.get(1).attributes().get("commerce.node.invocation_index")).isEqualTo(2);
        assertThat(recorder.spans()).noneMatch(span -> span.name().equals("graph.retrieveKnowledge"));
    }

    @Test
    void exceptionInNodeStillClosesSpanAndScope() throws Exception {
        Consumer<AgentRunState> boom = ignored -> {
            throw new IllegalStateException("node crash SECRET_PROBE");
        };
        CompiledGraph graph = AgentGraphConfiguration.compile(
                boom, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, ignored -> {
                }, recorder);

        assertThatThrownBy(() -> execute(graph, state(RouteDecision.CHAT, SqlLoopState.NextStep.ANSWER)))
                .isInstanceOf(RuntimeException.class);
        assertThat(recorder.spans()).anyMatch(span -> span.name().equals("graph.loadContext")
                && "ERROR".equals(span.status()));
        assertThat(context.current()).isNull();
    }

    private AgentRunState execute(CompiledGraph graph, AgentRunState run) {
        try (ObservationContext.ObservationScope ignored = context.start("req-graph", null, null)) {
            return AgentGraphConfiguration.invoke(graph, run, recorder);
        }
    }

    private AgentRunState state(RouteDecision route, SqlLoopState.NextStep nextStep) {
        AgentRunState run = new AgentRunState();
        run.setRunId("run-1");
        run.setConversationId(42L);
        run.setRoute(route);
        run.setFailureCode(null);
        SqlLoopState loop = new SqlLoopState();
        loop.setNextStep(nextStep);
        run.setSqlLoopState(loop);
        return run;
    }

    private CompiledGraph compileRoutes() throws Exception {
        List<String> executed = new ArrayList<>();
        Consumer<AgentRunState> record = run -> {
        };
        return AgentGraphConfiguration.compile(
                record,
                record,
                run -> {
                    executed.add("resolve");
                },
                record,
                run -> {
                    if (run.getSqlLoopState().getPhase() == SqlLoopState.Phase.INITIAL) {
                        run.getSqlLoopState().setNextStep(SqlLoopState.NextStep.TOOL);
                    } else {
                        run.getSqlLoopState().setNextStep(SqlLoopState.NextStep.VALIDATE);
                    }
                },
                run -> {
                    run.getSqlLoopState().setPhase(SqlLoopState.Phase.AFTER_TOOL);
                    run.getSqlLoopState().setNextStep(SqlLoopState.NextStep.ANSWER);
                },
                run -> run.getSqlLoopState().setNextStep(SqlLoopState.NextStep.EXECUTE),
                record,
                record,
                run -> run.setTurnId(99L),
                record,
                recorder);
    }
}
