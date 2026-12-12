package com.commerce.dataagent.domain.dto;

/**
 * 依赖探测结果，单个依赖失败时保留另一个依赖的真实状态。
 *
 * @param mysqlUp MySQL 连接探测是否成功。
 * @param milvusUp Milvus 连接探测是否成功。
 */
public record DependencyStatus(boolean mysqlUp, boolean milvusUp) {

    public boolean healthy() {
        return mysqlUp && milvusUp;
    }
}
