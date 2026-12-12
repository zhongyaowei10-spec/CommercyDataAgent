package com.commerce.dataagent.domain.vo;

/** 对外返回的依赖可用状态及整体健康结果。 */
public record DependencyHealthVO(String mysql, String milvus) {
}
