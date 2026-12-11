package com.commerce.dataagent.domain.dto;

public class KnowledgeSearchRequest {
    private String query;
    private String knowledgeType;

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public String getKnowledgeType() {
        return knowledgeType;
    }

    public void setKnowledgeType(String knowledgeType) {
        this.knowledgeType = knowledgeType;
    }
}
