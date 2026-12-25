package com.commerce.dataagent.service.health;

import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.domain.dto.DependencyStatus;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import org.junit.jupiter.api.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class DependencyHealthServiceTest {
    private final DatabaseHealthMapper db=mock(DatabaseHealthMapper.class);
    private final AnalyticsMapper analytics=mock(AnalyticsMapper.class);
    private final KnowledgeMapper knowledge=mock(KnowledgeMapper.class);
    private final KnowledgeVectorIndex vectors=mock(KnowledgeVectorIndex.class);
    private DependencyHealthService service;
    @BeforeEach void setup() {
        when(db.ping()).thenReturn(1);when(db.vectorVersion()).thenReturn("0.8.7");
        when(vectors.prepared()).thenReturn(true);when(vectors.configured()).thenReturn(true);when(vectors.spaceId()).thenReturn("space");
        when(vectors.modelId()).thenReturn("model");when(vectors.dimensions()).thenReturn(64);
        service=new DependencyHealthService(db,analytics,knowledge,vectors,false);
    }
    @Test void noPublishedKnowledgeDoesNotDisableCommerce() {
        DependencyStatus state=service.check();assertTrue(state.healthy());assertEquals("NOT_PUBLISHED",state.knowledge());assertEquals("DISABLED",state.worker());
    }
    @Test void extensionFailureIsDistinctFromDatabaseFailure() {
        when(db.vectorVersion()).thenReturn(null);DependencyStatus state=service.check();assertEquals("UP",state.postgresql());assertEquals("DOWN",state.pgvector());assertFalse(state.healthy());
    }
    @Test void databaseFailureDoesNotClaimModelFailure() {
        when(db.ping()).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("down"));
        DependencyStatus state=service.check();assertEquals("DOWN",state.postgresql());assertEquals("READY",state.embedding());
    }
    @Test void unconfiguredEmbeddingAndMissingDimensionAreExplicit() {
        when(vectors.configured()).thenReturn(false);when(vectors.prepared()).thenReturn(false);
        DependencyStatus state=service.check();assertEquals("NOT_CONFIGURED",state.embedding());assertEquals("NOT_PREPARED",state.pgvector());
    }
    @Test void publishedCandidateSpaceIsRecognizedAndWorkerIsOnlyConfigurationState() {
        when(analytics.activeVersion()).thenReturn("V2");KnowledgeBuildPO build=new KnowledgeBuildPO();build.setSpaceId("space");build.setStatus("INDEXED");when(knowledge.build("V2")).thenReturn(build);
        DependencyStatus state=new DependencyHealthService(db,analytics,knowledge,vectors,true).check();assertEquals("READY",state.knowledge());assertEquals("CONFIGURED",state.worker());
    }
}
