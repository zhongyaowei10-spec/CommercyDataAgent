package com.commerce.dataagent.domain.dto.evaluation;

import lombok.Data;
import tools.jackson.databind.JsonNode;

/** 样本编辑输入，definition 保存显式知识标注及参考契约。 */
@Data
public class EvaluationCaseRequest {
    private String caseKey;
    private String question;
    private String expectedBehavior;
    private String split;
    private JsonNode definition;
}
