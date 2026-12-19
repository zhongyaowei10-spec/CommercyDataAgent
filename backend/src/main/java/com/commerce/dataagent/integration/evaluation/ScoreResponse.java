package com.commerce.dataagent.integration.evaluation;

import java.math.BigDecimal;
import java.util.List;

/** Worker 仅返回评分和受控原因码，不返回执行指令或凭据。 */
public record ScoreResponse(Integer protocolVersion, String runId, String sampleId, String attemptId,
        String metricId, String metricVersion, String engineVersion, String judgeConfigHash,
        String status, BigDecimal score, String reason, List<Claim> claims) {
    public record Claim(String statement, Boolean supported) {
    }
}
