package com.commerce.dataagent.domain.vo;

/**
 * 对外返回的依赖可用状态及整体健康结果。
 *
 * @param mysql MySQL 探测结果的展示状态。
 * @param milvus Milvus 探测结果的展示状态。
 */
public record DependencyHealthVO(String mysql, String milvus) {
}
