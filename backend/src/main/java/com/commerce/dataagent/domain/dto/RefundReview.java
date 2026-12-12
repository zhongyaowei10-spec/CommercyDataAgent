package com.commerce.dataagent.domain.dto;

/** 退款审核结果与原因，审核权限及状态由服务层校验。 */
public record RefundReview(long refundId, Boolean approved, String reason) {
}
