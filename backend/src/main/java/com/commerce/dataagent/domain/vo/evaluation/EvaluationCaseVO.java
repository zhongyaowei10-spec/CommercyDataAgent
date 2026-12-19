package com.commerce.dataagent.domain.vo.evaluation;

import lombok.Data;
import tools.jackson.databind.JsonNode;

@Data
public class EvaluationCaseVO {
    private String caseKey;
    private String question;
    private String expectedBehavior;
    private String split;
    private JsonNode definition;
}
