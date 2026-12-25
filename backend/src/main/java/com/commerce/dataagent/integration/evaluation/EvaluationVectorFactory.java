package com.commerce.dataagent.integration.evaluation;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import com.commerce.dataagent.mapper.vector.PgVectorMapper;
import org.springframework.stereotype.Component;

/** 将向量 MyBatis 访问留在 integration，业务服务只取得索引适配器。 */
@Component
public final class EvaluationVectorFactory {
    private final PgVectorMapper client;
    private final KnowledgeEmbeddingModel embedding;
    public EvaluationVectorFactory(PgVectorMapper client,KnowledgeEmbeddingModel embedding) {
        this.client=client;this.embedding=embedding;
    }
    public EvaluationKnowledgeVectorIndex knowledge(String namespace) {
        return new EvaluationKnowledgeVectorIndex(client,embedding,namespace);
    }
    public EvaluationSchemaVectorIndex schema(String namespace) {
        return new EvaluationSchemaVectorIndex(client,embedding,namespace);
    }
}
