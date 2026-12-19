package com.commerce.dataagent.integration.evaluation;

/** 评分服务调用失败，仅携带协议允许的受控原因码，不携带响应正文或凭据。 */
public final class RagasClientException extends RuntimeException {
    private final String reason;

    public RagasClientException(String reason) {
        super("评分服务调用失败：" + reason);
        this.reason = reason;
    }

    public String getReason() {
        return reason;
    }
}
