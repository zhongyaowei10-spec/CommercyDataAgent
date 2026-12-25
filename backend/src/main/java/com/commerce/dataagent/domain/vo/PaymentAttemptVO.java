package com.commerce.dataagent.domain.vo;

import java.math.BigDecimal;
import java.time.Instant;

/** 后台履约详情中的支付尝试记录，按尝试序号稳定排序。 */
public record PaymentAttemptVO(int attemptNo, BigDecimal amount, String status,
                               String failureCode, Instant requestedAt) {
}
