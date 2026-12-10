package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record RefundVO(long id, String reason, RefundStatus status, Instant requestedAt, String reviewedBy,
                       String reviewReason, Instant reviewedAt, Instant refundedAt, BigDecimal refundedAmount) {
}
