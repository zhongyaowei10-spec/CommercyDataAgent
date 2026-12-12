package com.commerce.dataagent.integration.vector;

import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import io.milvus.client.MilvusServiceClient;
import org.springframework.stereotype.Component;

/** 独立集合避免SQL目录挤占原指标知识的TopK召回。 */
@Component
public class SqlSchemaVectorIndex extends KnowledgeVectorIndex {
    public SqlSchemaVectorIndex(MilvusServiceClient client,KnowledgeEmbeddingModel embedding) { super(client,embedding); }
    @Override public String collectionName() { return "sql_"+super.collectionName(); }
}
