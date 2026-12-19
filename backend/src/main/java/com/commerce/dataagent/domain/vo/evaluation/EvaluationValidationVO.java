package com.commerce.dataagent.domain.vo.evaluation;

import java.util.List;

public record EvaluationValidationVO(boolean valid, List<EvaluationValidationIssue> issues) {
}
