package com.commerce.dataagent.domain.dto;

public class KnowledgeRuleRequest {
    private long revision;
    private MetricRuleDTO rule;

    public long getRevision() {
        return revision;
    }

    public void setRevision(long revision) {
        this.revision = revision;
    }

    public MetricRuleDTO getRule() {
        return rule;
    }

    public void setRule(MetricRuleDTO rule) {
        this.rule = rule;
    }
}
