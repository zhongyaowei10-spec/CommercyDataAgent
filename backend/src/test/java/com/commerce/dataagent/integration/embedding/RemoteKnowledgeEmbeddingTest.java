package com.commerce.dataagent.integration.embedding;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RemoteKnowledgeEmbeddingTest {
    @Test
    void modelIdentityIncludesProviderEndpointButExcludesCredentials() {
        RemoteKnowledgeEmbedding first = new RemoteKnowledgeEmbedding("https://provider-one.invalid/embeddings", "first-key", "model", 64);
        RemoteKnowledgeEmbedding changedProvider = new RemoteKnowledgeEmbedding("https://provider-two.invalid/embeddings", "first-key", "model", 64);
        RemoteKnowledgeEmbedding rotatedKey = new RemoteKnowledgeEmbedding("https://provider-one.invalid/embeddings", "second-key", "model", 64);
        assertNotEquals(first.modelId(), changedProvider.modelId());
        assertEquals(first.modelId(), rotatedKey.modelId());
        assertFalse(first.modelId().contains("first-key"));
    }
}
