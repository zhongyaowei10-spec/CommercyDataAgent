package com.commerce.dataagent.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 购物车的数量、上限、归属与并发冲突失败。 */
public final class CartFailure extends ErrorResponseException {

    private CartFailure(HttpStatus status, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    public static CartFailure invalid(String detail) {
        return new CartFailure(HttpStatus.BAD_REQUEST, detail);
    }

    public static CartFailure conflict(String detail) {
        return new CartFailure(HttpStatus.CONFLICT, detail);
    }

    public static CartFailure missing(String detail) {
        return new CartFailure(HttpStatus.NOT_FOUND, detail);
    }
}
