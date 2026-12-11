package com.commerce.dataagent.domain.dto.agent;

public class AgentStartRequest {
    private AgentConditions initialConditions;

    public AgentConditions getInitialConditions() { return initialConditions; }
    public void setInitialConditions(AgentConditions initialConditions) { this.initialConditions = initialConditions; }
}

