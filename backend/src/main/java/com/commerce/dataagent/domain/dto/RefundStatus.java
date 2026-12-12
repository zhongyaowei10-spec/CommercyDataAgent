package com.commerce.dataagent.domain.dto;

/** 退款申请状态，审核与退款完成分别记录。 */
public enum RefundStatus {
    REQUESTED,
    APPROVED,
    REJECTED,
    FAILED,
    REFUNDED
}
