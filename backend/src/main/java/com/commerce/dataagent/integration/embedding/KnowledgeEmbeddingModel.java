package com.commerce.dataagent.integration.embedding;

import org.springframework.ai.embedding.EmbeddingModel;

/** 定义知识索引使用的向量模型能力及模型身份。 */
public interface KnowledgeEmbeddingModel extends EmbeddingModel {
    String modelId();
    default boolean configured() { return true; }
}
