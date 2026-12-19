package com.commerce.dataagent.exception;

import com.commerce.dataagent.domain.vo.evaluation.EvaluationValidationIssue;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 评测 API 的受控错误，只暴露校验位置和业务原因。 */
public final class EvaluationFailure extends ErrorResponseException {
    private EvaluationFailure(HttpStatus status, String message) {
        super(status, ProblemDetail.forStatusAndDetail(status, message), null);
    }

    public static EvaluationFailure invalid(List<EvaluationValidationIssue> issues) {
        EvaluationFailure failure = new EvaluationFailure(HttpStatus.BAD_REQUEST, "评测输入未通过校验。");
        failure.getBody().setProperty("issues", issues);
        return failure;
    }

    public static EvaluationFailure conflict() {
        return new EvaluationFailure(HttpStatus.CONFLICT, "版本已发布、已变化或存在历史引用，请重新读取。");
    }

    public static EvaluationFailure missing() {
        return new EvaluationFailure(HttpStatus.NOT_FOUND, "评测资源不存在。");
    }
}
