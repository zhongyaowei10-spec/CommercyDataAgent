package com.commerce.dataagent.domain.po;

import com.commerce.dataagent.domain.dto.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** 退款与交易事件的联表查询投影，审核人按访问权限返回。 */
public record RefundPO(long id, String reason, RefundStatus status, Instant requestedAt, String reviewedBy,
                       String reviewReason, Instant reviewedAt, Instant refundedAt, BigDecimal refundedAmount) {
}
