package com.commerce.dataagent.domain.dto;

/**
 * 退款审核结果与原因，审核权限及状态由服务层校验。
 *
 * @param refundId 本次审核对应的退款申请标识。
 * @param approved 审核是否通过；请求必须明确给出审核结论。
 * @param reason 运营审核退款时填写的审核说明。
 */
public record RefundReview(long refundId, Boolean approved, String reason) {
}
