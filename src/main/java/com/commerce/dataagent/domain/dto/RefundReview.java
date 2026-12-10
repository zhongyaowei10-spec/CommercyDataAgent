package com.commerce.dataagent.domain.dto;

public record RefundReview(long refundId, Boolean approved, String reason) {
}
