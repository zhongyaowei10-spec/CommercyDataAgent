package com.commerce.dataagent.domain.dto.agent;

/** 单轮独立运行状态；图内复制与持久化均使用快照，不能作为跨轮可变缓存。 */
public class AgentRunState {
    private long conversationId;
    private String runId;
    private long ownerId;
    private String ownerName;
    private String releaseVersion;
    private String question;
    private Long retryOf;
    private boolean trial;
    private AgentConditions confirmed = new AgentConditions();
    private AgentConditions draft;
    private AgentConditions resolved;
    private java.util.List<String> pendingFields = new java.util.ArrayList<>();
    private java.util.List<com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO> evidence = new java.util.ArrayList<>();
    private String exactMetric;
    private boolean retrievalFailed;
    private AgentIntentCandidate candidate;
    private String failureCode;
    private com.commerce.dataagent.domain.dto.agent.RouteDecision route;
    private com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard;
    private String message;
    private java.util.List<String> path = new java.util.ArrayList<>();
    private java.time.Instant startedAt;
    private long durationMs;
    private Long turnId;

    public long getConversationId() { return conversationId; }
    public void setConversationId(long conversationId) { this.conversationId = conversationId; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public long getOwnerId() { return ownerId; }
    public void setOwnerId(long ownerId) { this.ownerId = ownerId; }
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public String getReleaseVersion() { return releaseVersion; }
    public void setReleaseVersion(String releaseVersion) { this.releaseVersion = releaseVersion; }
    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }
    public Long getRetryOf() { return retryOf; }
    public void setRetryOf(Long retryOf) { this.retryOf = retryOf; }
    public boolean getTrial() { return trial; }
    public void setTrial(boolean trial) { this.trial = trial; }
    public AgentConditions getConfirmed() { return confirmed; }
    public void setConfirmed(AgentConditions confirmed) { this.confirmed = confirmed; }
    public AgentConditions getDraft() { return draft; }
    public void setDraft(AgentConditions draft) { this.draft = draft; }
    public AgentConditions getResolved() { return resolved; }
    public void setResolved(AgentConditions resolved) { this.resolved = resolved; }
    public java.util.List<String> getPendingFields() { return pendingFields; }
    public void setPendingFields(java.util.List<String> pendingFields) { this.pendingFields = pendingFields; }
    public java.util.List<com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO> getEvidence() { return evidence; }
    public void setEvidence(java.util.List<com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO> evidence) { this.evidence = evidence; }
    public String getExactMetric() { return exactMetric; }
    public void setExactMetric(String exactMetric) { this.exactMetric = exactMetric; }
    public boolean getRetrievalFailed() { return retrievalFailed; }
    public void setRetrievalFailed(boolean retrievalFailed) { this.retrievalFailed = retrievalFailed; }
    public AgentIntentCandidate getCandidate() { return candidate; }
    public void setCandidate(AgentIntentCandidate candidate) { this.candidate = candidate; }
    public String getFailureCode() { return failureCode; }
    public void setFailureCode(String failureCode) { this.failureCode = failureCode; }
    public com.commerce.dataagent.domain.dto.agent.RouteDecision getRoute() { return route; }
    public void setRoute(com.commerce.dataagent.domain.dto.agent.RouteDecision route) { this.route = route; }
    public com.commerce.dataagent.domain.vo.AnalyticsDashboardVO getDashboard() { return dashboard; }
    public void setDashboard(com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard) { this.dashboard = dashboard; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public java.util.List<String> getPath() { return path; }
    public void setPath(java.util.List<String> path) { this.path = path; }
    public java.time.Instant getStartedAt() { return startedAt; }
    public void setStartedAt(java.time.Instant startedAt) { this.startedAt = startedAt; }
    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
    public Long getTurnId() { return turnId; }
    public void setTurnId(Long turnId) { this.turnId = turnId; }
}

