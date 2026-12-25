package com.commerce.dataagent.domain.dto;

/** 数据库健康与可选能力就绪状态分开报告，未配模型不伪装数据库故障。 */
public record DependencyStatus(String postgresql,String pgvector,String knowledge,String embedding,String worker) {
    public boolean healthy() { return "UP".equals(postgresql) && ("READY".equals(pgvector) || "NOT_PREPARED".equals(pgvector)); }
}
