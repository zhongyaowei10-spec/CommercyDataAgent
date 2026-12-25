package com.commerce.dataagent.integration.vector;

import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import com.commerce.dataagent.mapper.vector.PgVectorMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KnowledgeVectorIndexTest {
    @Test
    void rejectsSearchWhenFrozenModelDiffersBeforeCallingDatabase() {
        PgVectorMapper client = mock(PgVectorMapper.class);
        KnowledgeEmbeddingModel embedding = mock(KnowledgeEmbeddingModel.class);
        when(embedding.modelId()).thenReturn("current");
        when(embedding.dimensions()).thenReturn(64);
        KnowledgeVectorIndex index = new KnowledgeVectorIndex(client, embedding);
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setModelId("old-model");
        build.setDimensions(64);
        build.setSpaceId("old_collection");
        assertThrows(AnalyticsFailure.class, () -> index.search(build, "实付", "METRIC_DEFINITION"));
        verifyNoInteractions(client);
    }

    @Test
    void documentIdsAreStableAcrossRetryAndDistinctAcrossVersions() {
        assertEquals(KnowledgeVectorIndex.documentId("V1", "entry"),
                KnowledgeVectorIndex.documentId("V1", "entry"));
        assertNotEquals(KnowledgeVectorIndex.documentId("V1", "entry"),
                KnowledgeVectorIndex.documentId("V2", "entry"));
    }
}
