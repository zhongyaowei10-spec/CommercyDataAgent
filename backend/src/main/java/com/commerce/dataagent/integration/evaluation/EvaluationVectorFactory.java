package com.commerce.dataagent.integration.evaluation;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import io.milvus.client.MilvusServiceClient;
import org.springframework.stereotype.Component;

/** 将外部 Milvus 客户端留在 integration，业务服务只取得索引适配器。 */
@Component
public final class EvaluationVectorFactory {
    private final MilvusServiceClient client;
    private final KnowledgeEmbeddingModel embedding;
    public EvaluationVectorFactory(MilvusServiceClient client,KnowledgeEmbeddingModel embedding) {
        this.client=client;this.embedding=embedding;
    }
    public EvaluationKnowledgeVectorIndex knowledge(String namespace) {
        return new EvaluationKnowledgeVectorIndex(client,embedding,namespace);
    }
    public EvaluationSchemaVectorIndex schema(String namespace) {
        return new EvaluationSchemaVectorIndex(client,embedding,namespace);
    }
}
