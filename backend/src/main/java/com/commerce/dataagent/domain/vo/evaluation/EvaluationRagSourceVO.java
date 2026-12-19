package com.commerce.dataagent.domain.vo.evaluation;

import lombok.Data;

/** 按知识域、阶段和来源分开的 RAG 成绩，禁止把合并结果当作向量成绩。 */
@Data
public class EvaluationRagSourceVO {
    private String key;
    private String domain;
    private String phase;
    private String source;
    private Integer requestedK;
    private EvaluationRagSummary summary;
}
