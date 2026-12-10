package com.commerce.dataagent.domain.po;

import com.commerce.dataagent.domain.dto.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record RefundPO(long id, String reason, RefundStatus status, Instant requestedAt, String reviewedBy,
                       String reviewReason, Instant reviewedAt, Instant refundedAt, BigDecimal refundedAmount) {
}
