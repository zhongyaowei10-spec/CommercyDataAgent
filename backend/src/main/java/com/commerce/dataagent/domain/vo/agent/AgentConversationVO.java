package com.commerce.dataagent.domain.vo.agent;

public class AgentConversationVO {
    private Long id;
    private java.time.Instant createdAt;
    private AgentConditionsVO confirmed;
    private java.util.List<AgentTurnVO> turns = new java.util.ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public java.time.Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(java.time.Instant createdAt) { this.createdAt = createdAt; }
    public AgentConditionsVO getConfirmed() { return confirmed; }
    public void setConfirmed(AgentConditionsVO confirmed) { this.confirmed = confirmed; }
    public java.util.List<AgentTurnVO> getTurns() { return turns; }
    public void setTurns(java.util.List<AgentTurnVO> turns) { this.turns = turns; }
}

