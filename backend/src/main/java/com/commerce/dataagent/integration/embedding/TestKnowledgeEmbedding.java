package com.commerce.dataagent.integration.embedding;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 仅在索引集成测试中启用，用稳定词元向量验证真实 pgvector 的持久化与过滤。 */
@Component
@Profile("knowledge-index-test")
public class TestKnowledgeEmbedding implements KnowledgeEmbeddingModel {
    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> values = new ArrayList<>();
        for (int index = 0; index < request.getInstructions().size(); index++) {
            values.add(new Embedding(embed(request.getInstructions().get(index)), index));
        }
        return new EmbeddingResponse(values);
    }

    @Override
    public float[] embed(String text) {
        String normalized = text.toLowerCase(Locale.ROOT);
        float[] vector = new float[64];
        for (int index = 0; index < normalized.length(); index++) {
            int end = Math.min(normalized.length(), index + 3);
            int bucket = Math.floorMod(normalized.substring(index, end).hashCode(), vector.length);
            vector[bucket] += 1;
        }
        vector[0] += 0.01f;
        return vector;
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public int dimensions() {
        return 64;
    }

    @Override
    public String modelId() {
        return "test-hash-v1";
    }
}
