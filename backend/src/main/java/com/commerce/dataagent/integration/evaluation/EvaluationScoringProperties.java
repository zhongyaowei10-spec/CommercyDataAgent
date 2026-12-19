package com.commerce.dataagent.integration.evaluation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 评分 Worker 与评判配置的服务端绑定。
 *
 * <p>评判配置摘要仅由冻结语义字段计算（标识、引擎、提示版本与摘要、模型、provider、采样参数），
 * 不包含 API Key、服务令牌、传输地址或超时。秘密字段不生成 toString，也不落库或写日志。
 */
@Component
@ConfigurationProperties("commerce.evaluation.scoring")
@Getter
@Setter
public class EvaluationScoringProperties {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private String workerUrl = "";
    private String workerToken = "";
    private int workerTimeoutSeconds = 30;
    private String judgeConfigId = "judge-local-v1";
    private String judgeProvider = "openai";
    private String judgeModel = "";
    private String judgeEngineVersion = "ragas-0.4.4";
    private String judgePromptVersion = "faithfulness-zh-v1";
    private String judgePromptDigest = "12155ecdf368c16b24f65a8e343d018b862fda9294abc7c5032f9ff704eccab0";
    private double judgeTemperature = 0.0;
    private double judgeTopP = 1.0;
    private int judgeMaxTokens = 2048;

    public String judgeConfigHash() {
        Map<String, Object> document = new TreeMap<>();
        document.put("configId", judgeConfigId == null ? "" : judgeConfigId.trim());
        document.put("engineVersion", judgeEngineVersion == null ? "" : judgeEngineVersion.trim());
        document.put("maxTokens", judgeMaxTokens);
        document.put("model", judgeModel == null ? "" : judgeModel.trim());
        document.put("promptDigest", judgePromptDigest == null ? "" : judgePromptDigest.trim());
        document.put("promptVersion", judgePromptVersion == null ? "" : judgePromptVersion.trim());
        document.put("provider", judgeProvider == null ? "" : judgeProvider.trim().toLowerCase(java.util.Locale.ROOT));
        document.put("temperature", judgeTemperature);
        document.put("topP", judgeTopP);
        String canonical = JSON.writeValueAsString(document);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    public boolean judgeValid() {
        if (judgeConfigId == null || judgeConfigId.isBlank() || judgeEngineVersion == null || judgeEngineVersion.isBlank()
                || judgePromptVersion == null || judgePromptVersion.isBlank()
                || judgePromptDigest == null || !judgePromptDigest.matches("[a-f0-9]{64}")) {
            return false;
        }
        return Double.isFinite(judgeTemperature) && Double.isFinite(judgeTopP) && judgeMaxTokens >= 64;
    }
}
