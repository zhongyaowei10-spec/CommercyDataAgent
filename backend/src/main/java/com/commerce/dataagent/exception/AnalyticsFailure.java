package com.commerce.dataagent.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

public class AnalyticsFailure extends ErrorResponseException {
    public AnalyticsFailure(HttpStatus status, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    public static AnalyticsFailure invalid(String detail) {
        return new AnalyticsFailure(HttpStatus.BAD_REQUEST, detail);
    }

    public static AnalyticsFailure unavailable(String detail) {
        return new AnalyticsFailure(HttpStatus.SERVICE_UNAVAILABLE, detail);
    }
}
