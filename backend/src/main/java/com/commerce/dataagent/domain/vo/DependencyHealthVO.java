package com.commerce.dataagent.domain.vo;

/** 依赖状态响应，Worker 的 CONFIGURED 只表示启用，不代表远程评分已通过。 */
public record DependencyHealthVO(String postgresql,String pgvector,String knowledge,String embedding,String worker) { }
