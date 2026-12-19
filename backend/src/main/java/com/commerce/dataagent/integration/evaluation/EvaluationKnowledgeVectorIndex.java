package com.commerce.dataagent.integration.evaluation;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import io.milvus.client.MilvusServiceClient;

/** 独立集合避免同名V1跨基线或线上重建相互覆盖。 */
public final class EvaluationKnowledgeVectorIndex extends KnowledgeVectorIndex {
    private final String namespace;
    public EvaluationKnowledgeVectorIndex(MilvusServiceClient client,KnowledgeEmbeddingModel embedding,String namespace) {
        super(client,embedding);this.namespace=namespace;
    }
    @Override public String collectionName() { return "eval_"+namespace+"_"+super.collectionName(); }
}
