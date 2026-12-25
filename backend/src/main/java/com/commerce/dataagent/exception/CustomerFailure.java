package com.commerce.dataagent.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;
import org.springframework.http.ProblemDetail;

/** 顾客账号、资料与地址簿的业务失败，响应不包含密码、哈希或他人联系方式。 */
public final class CustomerFailure extends ErrorResponseException {

    private CustomerFailure(HttpStatus status, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    public static CustomerFailure invalid(String detail) {
        return new CustomerFailure(HttpStatus.BAD_REQUEST, detail);
    }

    public static CustomerFailure conflict(String detail) {
        return new CustomerFailure(HttpStatus.CONFLICT, detail);
    }

    public static CustomerFailure missing(String detail) {
        return new CustomerFailure(HttpStatus.NOT_FOUND, detail);
    }
}
