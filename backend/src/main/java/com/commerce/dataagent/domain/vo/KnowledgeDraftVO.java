package com.commerce.dataagent.domain.vo;

import java.util.List;
import java.time.Instant;
import com.commerce.dataagent.domain.dto.MetricRuleDTO;

public class KnowledgeDraftVO {
    private long id;
    private long revision;
    private String sourceVersion;
    private Instant createdAt;
    private List<KnowledgeEntryVO> entries;
    private List<MetricRuleDTO> rules;

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getRevision() {
        return revision;
    }

    public void setRevision(long revision) {
        this.revision = revision;
    }

    public String getSourceVersion() {
        return sourceVersion;
    }

    public void setSourceVersion(String sourceVersion) {
        this.sourceVersion = sourceVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public List<KnowledgeEntryVO> getEntries() {
        return entries;
    }

    public void setEntries(List<KnowledgeEntryVO> entries) {
        this.entries = entries;
    }

    public List<MetricRuleDTO> getRules() {
        return rules;
    }

    public void setRules(List<MetricRuleDTO> rules) {
        this.rules = rules;
    }
}
