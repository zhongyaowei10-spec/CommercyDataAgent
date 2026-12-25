package com.commerce.dataagent.domain.po.checkout;

/** 幂等提交记录。 */
public record SubmissionPO(long ownerId, String idempotencyKey, String requestDigest,
                           long previewId, String orderNumber, String status) {
}
