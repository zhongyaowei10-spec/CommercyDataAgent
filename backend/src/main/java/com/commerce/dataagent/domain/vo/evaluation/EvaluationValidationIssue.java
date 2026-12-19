package com.commerce.dataagent.domain.vo.evaluation;

/** 可直接展示的字段级校验结果，不包含原始 SQL 或秘密正文。 */
public record EvaluationValidationIssue(String path, String code, String message) {
}
