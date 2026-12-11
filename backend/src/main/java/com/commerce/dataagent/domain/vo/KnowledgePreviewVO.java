package com.commerce.dataagent.domain.vo;

public class KnowledgePreviewVO {
    private long revision;
    private AnalyticsDashboardVO current;
    private AnalyticsDashboardVO candidate;

    public long getRevision() {
        return revision;
    }

    public void setRevision(long revision) {
        this.revision = revision;
    }

    public AnalyticsDashboardVO getCurrent() {
        return current;
    }

    public void setCurrent(AnalyticsDashboardVO current) {
        this.current = current;
    }

    public AnalyticsDashboardVO getCandidate() {
        return candidate;
    }

    public void setCandidate(AnalyticsDashboardVO candidate) {
        this.candidate = candidate;
    }
}
