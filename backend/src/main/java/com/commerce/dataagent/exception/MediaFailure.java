package com.commerce.dataagent.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 图片上传、关联与清理的业务失败，响应不包含存储路径或凭据。 */
public final class MediaFailure extends ErrorResponseException {

    private MediaFailure(HttpStatus status, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    public static MediaFailure invalid(String detail) {
        return new MediaFailure(HttpStatus.BAD_REQUEST, detail);
    }

    public static MediaFailure conflict(String detail) {
        return new MediaFailure(HttpStatus.CONFLICT, detail);
    }

    public static MediaFailure missing(String detail) {
        return new MediaFailure(HttpStatus.NOT_FOUND, detail);
    }
}
