package com.commerce.dataagent.exception;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 结算预览与提交的冲突、过期与变价需确认失败。 */
public final class PreviewFailure extends ErrorResponseException {

    private PreviewFailure(HttpStatus status, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    public static PreviewFailure invalid(String detail) {
        return new PreviewFailure(HttpStatus.BAD_REQUEST, detail);
    }

    public static PreviewFailure conflict(String detail) {
        return new PreviewFailure(HttpStatus.CONFLICT, detail);
    }

    public static PreviewFailure missing(String detail) {
        return new PreviewFailure(HttpStatus.NOT_FOUND, detail);
    }

    public static PreviewFailure priceChange(String detail, List<?> changes) {
        PreviewFailure failure = conflict(detail);
        failure.getBody().setProperty("priceChanges", changes);
        return failure;
    }
}
