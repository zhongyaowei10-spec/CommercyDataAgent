package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.config.AgentGraphConfiguration;
import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.dto.agent.RouteDecision;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgentGraphTest {
    @Test
    void realGraphExecutesSevenNodesOnlyForQueryAndSavesEveryOtherRoute() throws Exception {
        for (RouteDecision route : RouteDecision.values()) {
            AgentRunState input = new AgentRunState();
            input.setRoute(route);
            AgentRunState output = AgentGraphConfiguration.invoke(
                    AgentGraphConfiguration.compile(s -> {}, s -> {}, s -> {}, s -> {},
                            s -> {}, s -> {}, s -> {}), input);
            List<String> expected = route == RouteDecision.QUERY
                    ? List.of("loadContext", "retrieveKnowledge", "parseIntent", "validateRoute", "executeQuery", "composeAnswer", "saveTurn")
                    : List.of("loadContext", "retrieveKnowledge", "parseIntent", "validateRoute", "composeAnswer", "saveTurn");
            assertEquals(expected, output.getPath(), route.name());
        }
    }
}
