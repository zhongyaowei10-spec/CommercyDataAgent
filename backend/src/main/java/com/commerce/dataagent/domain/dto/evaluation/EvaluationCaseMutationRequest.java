package com.commerce.dataagent.domain.dto.evaluation;
import lombok.Data;

@Data
public class EvaluationCaseMutationRequest {
    private String expectedHash;
    private EvaluationCaseRequest sample;
}
