package com.commerce.dataagent.integration.evaluation;
import com.commerce.dataagent.integration.vector.SqlSchemaVectorIndex;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import io.milvus.client.MilvusServiceClient;

public final class EvaluationSchemaVectorIndex extends SqlSchemaVectorIndex {
    private final String namespace;
    public EvaluationSchemaVectorIndex(MilvusServiceClient client,KnowledgeEmbeddingModel embedding,String namespace) {
        super(client,embedding);this.namespace=namespace;
    }
    @Override public String collectionName() { return "eval_"+namespace+"_"+super.collectionName(); }
}
