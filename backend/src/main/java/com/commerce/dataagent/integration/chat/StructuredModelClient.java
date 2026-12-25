package com.commerce.dataagent.integration.chat;
import com.commerce.dataagent.integration.SqlDeadline;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.openai.*;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

/** 完整 schema 加严格 Java 解码；不剥离围栏、不修复 JSON、不自动重试。 */
final class StructuredModelClient {
    private final String endpoint;
    private final String key;
    private final String model;
    private final boolean strictSchema;
    private final Semaphore permits = new Semaphore(4);
    private final ObservationRecorder recorder;
    private final JsonMapper json = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(tools.jackson.databind.cfg.EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .withCoercionConfig(LogicalType.Boolean, c -> c.setCoercion(CoercionInputShape.String,CoercionAction.Fail)
            .setCoercion(CoercionInputShape.Integer,CoercionAction.Fail).setCoercion(CoercionInputShape.Float,CoercionAction.Fail))
        .withCoercionConfig(LogicalType.Textual, c -> c.setCoercion(CoercionInputShape.Integer,CoercionAction.Fail)
            .setCoercion(CoercionInputShape.Float,CoercionAction.Fail).setCoercion(CoercionInputShape.Boolean,CoercionAction.Fail))
        .withCoercionConfig(LogicalType.Integer, c -> c.setCoercion(CoercionInputShape.String, CoercionAction.Fail))
        .build();
    StructuredModelClient(String endpoint, String key, String model, boolean strictSchema) {
        this(endpoint, key, model, strictSchema, null);
    }
    StructuredModelClient(String endpoint, String key, String model, boolean strictSchema,
            ObservationRecorder recorder) {
        this.endpoint=endpoint; this.key=key; this.model=model; this.strictSchema=strictSchema;
        this.recorder=recorder;
    }
    <T> T structured(String instructions, Object input, Class<T> type, long remainingMillis) {
        String schema = new BeanOutputConverter<>(type).getJsonSchema();
        String content = call(instructions + "\n只输出单个符合以下 schema 的 JSON 对象，所有协议必需字段必须存在，禁止文本包裹或代码围栏：\n" + schema, input, schema, remainingMillis);
        boolean sqlResponse = type == com.commerce.dataagent.domain.dto.sql.SqlAgentResult.class;
        tools.jackson.databind.JsonNode node;
        if (sqlResponse) {
            node = json.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(content);
        } else {
            node = json.readTree(content);
        }
        if(type==com.commerce.dataagent.domain.dto.agent.ChatIntentResult.class){
            required(node,"protocolVersion","intent","action","textOutputPreference","question","conditionPatch","missingFields");
        }
        if (sqlResponse) {
            required(node,"protocolVersion","status","candidate","missingFields","evidence","failureCode","toolRequests");
            if (!node.get("toolRequests").isArray()) {
                throw new IllegalArgumentException("工具请求须为数组。");
            }
            for (tools.jackson.databind.JsonNode request : node.get("toolRequests")) {
                required(request, "requestId", "name", "arguments");
                tools.jackson.databind.JsonNode args = request.get("arguments");
                if (com.commerce.dataagent.domain.dto.sql.SqlToolRequest.BUSINESS.equals(request.get("name").asString())) {
                    required(args, "query", "types");
                    if (args.has("tables") || args.has("columns") || (args.has("topK") && !args.get("topK").isIntegralNumber())) {
                        throw new IllegalArgumentException("业务工具参数无效。");
                    }
                } else {
                    required(args, "tables", "columns");
                    if (args.has("query") || args.has("types") || args.has("topK")) {
                        throw new IllegalArgumentException("目录工具参数无效。");
                    }
                }
            }
            if(node.hasNonNull("candidate")){typedCandidate(node.get("candidate"),false);}
            return json.readerFor(type).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(content);
        }
        return json.readValue(content, type);
    }
    String call(String instructions, Object input, String schema, long remainingMillis) {
        if (SqlDeadline.active()) {
            remainingMillis = SqlDeadline.remaining(remainingMillis);
        }
        if (endpoint.isBlank() || key.isBlank() || model.isBlank() || remainingMillis < 1000 || !permits.tryAcquire()) {
            throw new IllegalStateException("模型未配置、繁忙或本轮预算已耗尽。");
        }
        ObservationRecorder.SpanHandle span = recorder == null ? null : recorder.start("model.generation", "GENERATION",
            Map.of("gen_ai.operation.name", "chat", "gen_ai.system", "openai",
                    "gen_ai.request.model", model, "commerce.outcome", "SUCCESS"));
        try {
            OpenAiChatOptions.Builder options = OpenAiChatOptions.builder().baseUrl(endpoint).apiKey(key).model(model)
                .timeout(Duration.ofMillis(Math.min(30000, remainingMillis))).maxRetries(0).maxTokens(4000);
            if ("api.deepseek.com".equalsIgnoreCase(java.net.URI.create(endpoint).getHost())) {
                options.extraBody(Map.of("thinking", Map.of("type", "disabled")));
            }
            if (strictSchema && schema != null) {
                options.responseFormat(OpenAiChatModel.ResponseFormat.builder().jsonSchema(schema).strict(true).build());
            }
            String content = ChatClient.create(OpenAiChatModel.builder().options(options.build()).build()).prompt()
                .system(instructions).user(json.writeValueAsString(input)).call().content();
            if (content == null || content.isBlank() || content.length() > 64000) {
                throw new IllegalArgumentException("模型输出格式无效。");
            }
            return content;
        } catch (IllegalArgumentException invalid) {
            if (span != null) { span.markError("INVALID_OUTPUT"); }
            throw invalid;
        } catch (RuntimeException unavailable) {
            if (span != null) { span.markError("MODEL_UNAVAILABLE"); }
            throw unavailable;
        } finally {
            permits.release();
            if (span != null) { span.close(); }
        }
    }

    private void required(tools.jackson.databind.JsonNode node,String... fields){
        if(!node.isObject()){throw new IllegalArgumentException("协议须为对象。");}
        for(String field:fields){if(!node.has(field)){throw new IllegalArgumentException("协议字段缺失。");}}
    }
    private void typedCandidate(tools.jackson.databind.JsonNode node,boolean nested){
        required(node,"sql","parameters","metricChecks","columns");
        if(!node.get("parameters").isArray() || !node.get("metricChecks").isArray() || !node.get("columns").isArray()){throw new IllegalArgumentException("参数须为数组。");}
        for(tools.jackson.databind.JsonNode parameter:node.get("parameters")){
            required(parameter,"type","value");
            // 历史参数反序列化器兼容旧快照，模型输入必须在此处单独封闭字段。
            if(parameter.size() != 2 || !parameter.get("type").isString() || (!parameter.get("value").isString() && !parameter.get("value").isNull())){throw new IllegalArgumentException("参数类型无效。");}
        }
        if(node.hasNonNull("comparison")){
            if(nested){throw new IllegalArgumentException("比较候选不能嵌套。");}typedCandidate(node.get("comparison"),true);
        }
    }
}
