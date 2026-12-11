package com.commerce.dataagent.domain.entity;

public class AgentConversation {
    private Long id;
    private long ownerId;
    private String initialJson;
    private String confirmedJson;
    private String draftJson;
    private String pendingJson;
    private String runToken;
    private java.time.Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getOwnerId() { return ownerId; }
    public void setOwnerId(long ownerId) { this.ownerId = ownerId; }
    public String getInitialJson() { return initialJson; }
    public void setInitialJson(String initialJson) { this.initialJson = initialJson; }
    public String getConfirmedJson() { return confirmedJson; }
    public void setConfirmedJson(String confirmedJson) { this.confirmedJson = confirmedJson; }
    public String getDraftJson() { return draftJson; }
    public void setDraftJson(String draftJson) { this.draftJson = draftJson; }
    public String getPendingJson() { return pendingJson; }
    public void setPendingJson(String pendingJson) { this.pendingJson = pendingJson; }
    public String getRunToken() { return runToken; }
    public void setRunToken(String runToken) { this.runToken = runToken; }
    public java.time.Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(java.time.Instant createdAt) { this.createdAt = createdAt; }
}

