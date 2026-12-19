package com.commerce.dataagent.integration.evaluation;

import java.util.List;

/** 不携带数据库、模型凭据或参考 SQL 的 Worker 输入。 */
public record ScoreRequest(Integer protocolVersion, String runId, String sampleId, String attemptId,
        String metricId, String metricVersion, String question, String response,
        List<String> retrievedContexts, String judgeConfigId) {
}
