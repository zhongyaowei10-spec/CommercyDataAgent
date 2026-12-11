package com.commerce.dataagent.service;

import org.springframework.ai.embedding.EmbeddingModel;

public interface KnowledgeEmbeddingModel extends EmbeddingModel {
    String modelId();
}
