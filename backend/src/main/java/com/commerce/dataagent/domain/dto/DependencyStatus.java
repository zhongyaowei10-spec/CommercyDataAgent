package com.commerce.dataagent.domain.dto;

/** 依赖探测结果，单个依赖失败时保留另一个依赖的真实状态。 */
public record DependencyStatus(boolean mysqlUp, boolean milvusUp) {

    public boolean healthy() {
        return mysqlUp && milvusUp;
    }
}
