package com.commerce.dataagent.exception;

import com.commerce.dataagent.domain.dto.OrderStatus;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

public final class OrderFailure extends ErrorResponseException {

    private OrderFailure(HttpStatus status, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    public static OrderFailure missing() {
        return new OrderFailure(HttpStatus.NOT_FOUND, "订单不存在。");
    }

    public static OrderFailure missing(String detail) {
        return new OrderFailure(HttpStatus.NOT_FOUND, detail);
    }

    public static OrderFailure invalid(String detail) {
        return new OrderFailure(HttpStatus.BAD_REQUEST, detail);
    }

    public static OrderFailure conflict(String detail) {
        return new OrderFailure(HttpStatus.CONFLICT, detail);
    }

    public static OrderFailure conflict(OrderStatus status, String detail) {
        OrderFailure failure = conflict(detail);
        failure.getBody().setProperty("orderStatus", status.name());
        return failure;
    }
}
