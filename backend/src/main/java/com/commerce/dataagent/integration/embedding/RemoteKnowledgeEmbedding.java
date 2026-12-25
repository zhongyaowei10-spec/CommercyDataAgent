package com.commerce.dataagent.integration.embedding;
import com.commerce.dataagent.integration.SqlDeadline;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 封装 OpenAI 兼容 Embedding 协议、超时及响应转换。 */
@Component
@Profile("!knowledge-index-test")
public class RemoteKnowledgeEmbedding implements KnowledgeEmbeddingModel {
    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final int dimensions;
    private final RestClient http;
    private final HttpClient client;

    public RemoteKnowledgeEmbedding(@Value("${commerce.embedding.endpoint:}") String endpoint,
                                     @Value("${commerce.embedding.api-key:}") String apiKey,
                                     @Value("${commerce.embedding.model:}") String model,
                                     @Value("${commerce.embedding.dimensions:1536}") int dimensions) {
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.model = model;
        this.dimensions = dimensions;
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        if (endpoint.isBlank() || apiKey.isBlank() || model.isBlank() || dimensions < 1 || dimensions > 32768) {
            throw new IllegalStateException("Embedding endpoint、model、dimensions 和 API Key 尚未配置完整。");
        }
        RestClient requestClient = http;
        if (SqlDeadline.active()) {
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
            factory.setReadTimeout(Duration.ofMillis(SqlDeadline.remaining(30000)));
            requestClient = http.mutate().requestFactory(factory).build();
        }
        Map<?, ?> response = requestClient.post().uri(endpoint).header("Authorization", "Bearer " + apiKey)
                .body(Map.of("model", model, "input", request.getInstructions(), "dimensions", dimensions))
                .retrieve().body(Map.class);
        if (response == null || !(response.get("data") instanceof List<?> rows) || rows.size() != request.getInstructions().size()) {
            throw new IllegalStateException("Embedding 返回的向量数量不正确。");
        }
        List<Embedding> embeddings = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            if (!(rows.get(index) instanceof Map<?, ?> row) || !(row.get("embedding") instanceof List<?> numbers)
                    || numbers.size() != dimensions || !(row.get("index") instanceof Number position)) {
                throw new IllegalStateException("Embedding 返回的维度或索引不正确。");
            }
            float[] vector = new float[dimensions];
            for (int column = 0; column < dimensions; column++) {
                if (!(numbers.get(column) instanceof Number number) || !Float.isFinite(number.floatValue())) {
                    throw new IllegalStateException("Embedding 含无效向量值。");
                }
                vector[column] = number.floatValue();
            }
            embeddings.add(new Embedding(vector, position.intValue()));
        }
        embeddings.sort(java.util.Comparator.comparing(Embedding::getIndex));
        for (int index = 0; index < embeddings.size(); index++) {
            if (embeddings.get(index).getIndex() != index) {
                throw new IllegalStateException("Embedding 索引不连续。");
            }
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public boolean configured() { return !endpoint.isBlank() && !apiKey.isBlank() && !model.isBlank() && dimensions>0 && dimensions<=16000; }

    @Override
    public String modelId() {
        if (model.isBlank()) {
            return "unconfigured";
        }
        String endpointId = UUID.nameUUIDFromBytes(endpoint.getBytes(StandardCharsets.UTF_8)).toString().substring(0, 12);
        return model + "@" + endpointId;
    }
}
