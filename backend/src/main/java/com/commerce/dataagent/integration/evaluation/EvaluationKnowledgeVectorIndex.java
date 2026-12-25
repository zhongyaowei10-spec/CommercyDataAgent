package com.commerce.dataagent.integration.evaluation;

import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import com.commerce.dataagent.mapper.vector.PgVectorMapper;

/** 评测 namespace 与普通线上知识严格分离。 */
public final class EvaluationKnowledgeVectorIndex extends KnowledgeVectorIndex {
    private final String namespace;
    public EvaluationKnowledgeVectorIndex(PgVectorMapper mapper,KnowledgeEmbeddingModel embedding,String namespace) {
        super(mapper,embedding);
        if(namespace==null || !namespace.matches("[a-z0-9_]{1,64}")) { throw new IllegalArgumentException("评测命名空间无效。"); }
        this.namespace="eval_"+namespace;
    }
    @Override protected String namespace() { return namespace; }
}
