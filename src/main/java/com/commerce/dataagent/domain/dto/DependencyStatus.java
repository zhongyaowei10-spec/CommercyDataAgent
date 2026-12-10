package com.commerce.dataagent.domain.dto;

public record DependencyStatus(boolean mysqlUp, boolean milvusUp) {

    public boolean healthy() {
        return mysqlUp && milvusUp;
    }
}
