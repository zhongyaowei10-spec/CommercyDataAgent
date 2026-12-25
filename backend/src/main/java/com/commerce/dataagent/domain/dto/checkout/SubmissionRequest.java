package com.commerce.dataagent.domain.dto.checkout;

/** 新结算提交请求；幂等键须由客户端在一次提交意图中复用。 */
public record SubmissionRequest(long previewId, String idempotencyKey) {
}
