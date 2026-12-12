package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 退款处理快照，未审核或未完成的时间及金额可为空。
 *
 * @param id 退款申请标识，用于审核和展示处理结果。
 * @param reason 顾客提交的退款原因说明。
 * @param status 退款申请的审核及资金处理状态，区别于订单状态。
 * @param requestedAt 退款申请提交的 UTC 时刻。
 * @param reviewedBy 审核退款申请的后台用户名。
 * @param reviewReason 退款审核通过或拒绝的说明。
 * @param reviewedAt 退款审核完成的 UTC 时刻。
 * @param refundedAt 退款成功的 UTC 时刻；未成功时为空。
 * @param refundedAmount 已经成功退回的金额，人民币元。
 */
public record RefundVO(long id, String reason, RefundStatus status, Instant requestedAt, String reviewedBy,
                       String reviewReason, Instant reviewedAt, Instant refundedAt, BigDecimal refundedAmount) {
}
