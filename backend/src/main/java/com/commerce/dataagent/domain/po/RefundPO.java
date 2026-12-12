package com.commerce.dataagent.domain.po;

import com.commerce.dataagent.domain.dto.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 退款与交易事件的联表查询投影，审核人按访问权限返回。
 *
 * @param id 退款申请数据库主键。
 * @param reason 顾客提交的退款原因说明。
 * @param status 退款申请的审核及资金处理状态，区别于订单状态。
 * @param requestedAt 退款申请提交的 UTC 时刻。
 * @param reviewedBy 审核退款申请的后台用户名。
 * @param reviewReason 退款审核通过或拒绝的说明。
 * @param reviewedAt 退款审核完成的 UTC 时刻。
 * @param refundedAt 退款成功的 UTC 时刻；未成功时为空。
 * @param refundedAmount 已经成功退回的金额，人民币元。
 */
public record RefundPO(long id, String reason, RefundStatus status, Instant requestedAt, String reviewedBy,
                       String reviewReason, Instant reviewedAt, Instant refundedAt, BigDecimal refundedAmount) {
}
