package com.commerce.dataagent.domain.dto;

/** 顾客提交的退款申请，数据归属由服务层校验。 */
public record RefundRequest(String reason) {
}
