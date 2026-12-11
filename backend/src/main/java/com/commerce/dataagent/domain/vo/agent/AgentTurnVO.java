package com.commerce.dataagent.domain.vo.agent;

public class AgentTurnVO {
    private Long id;
    private String runId;
    private Long retryOf;
    private String question;
    private String releaseVersion;
    private String status;
    private String message;
    private long durationMs;
    private java.time.Instant createdAt;
    private AgentConditionsVO conditions;
    private java.util.List<String> pendingFields;
    private java.util.List<AgentEvidenceVO> evidence;
    private java.util.List<String> path;
    private com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public Long getRetryOf() { return retryOf; }
    public void setRetryOf(Long retryOf) { this.retryOf = retryOf; }
    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }
    public String getReleaseVersion() { return releaseVersion; }
    public void setReleaseVersion(String releaseVersion) { this.releaseVersion = releaseVersion; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
    public java.time.Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(java.time.Instant createdAt) { this.createdAt = createdAt; }
    public AgentConditionsVO getConditions() { return conditions; }
    public void setConditions(AgentConditionsVO conditions) { this.conditions = conditions; }
    public java.util.List<String> getPendingFields() { return pendingFields; }
    public void setPendingFields(java.util.List<String> pendingFields) { this.pendingFields = pendingFields; }
    public java.util.List<AgentEvidenceVO> getEvidence() { return evidence; }
    public void setEvidence(java.util.List<AgentEvidenceVO> evidence) { this.evidence = evidence; }
    public java.util.List<String> getPath() { return path; }
    public void setPath(java.util.List<String> path) { this.path = path; }
    public com.commerce.dataagent.domain.vo.AnalyticsDashboardVO getDashboard() { return dashboard; }
    public void setDashboard(com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard) { this.dashboard = dashboard; }
}

