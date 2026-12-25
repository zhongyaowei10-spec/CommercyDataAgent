package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class SqlKnowledgeServiceTest {
    @Test
    void preparedActiveIndexWithCurrentEmbeddingIdentityTakesPrecedenceOverOldCandidateBuild() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        KnowledgeBuildPO old = new KnowledgeBuildPO();
        old.setVersion("V2"); old.setStatus("INDEXED"); old.setModelId("old");
        KnowledgeBuildPO current = new KnowledgeBuildPO();
        current.setVersion("V2"); current.setStatus("INDEXED"); current.setModelId("current"); current.setDimensions(64);
        when(index.modelId()).thenReturn("current"); when(index.dimensions()).thenReturn(64);
        when(mapper.build("V2")).thenReturn(old);
        when(mapper.releaseIndex("V2", "current", 64, null)).thenReturn(current);
        when(index.search(current, "近义问法", null, 8)).thenReturn(List.of());
        AgentRunState run = new AgentRunState(); run.setQuestion("近义问法"); run.setReleaseVersion("V2");
        new SqlKnowledgeService(mapper, index).recall(run);
        verify(index).search(current, "近义问法", null, 8);
        verify(index, never()).search(eq(old), anyString(), any(), anyInt());
        assertFalse(run.getRetrievalFailed());
    }

    @Test
    void exactPublishedAliasSurvivesVectorFailureAndWrongVersionEvidenceIsDiscarded() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        KnowledgeEntry alias = new KnowledgeEntry();
        alias.setEntryId("alias"); alias.setKnowledgeType("BUSINESS_ALIAS");
        alias.setTitle("付款金额"); alias.setTargetId("paidAmount");
        when(mapper.exactAliases("V1", "付款金额")).thenReturn(List.of(alias));
        when(mapper.releaseEntries("V1")).thenReturn(List.of(alias));
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion("V1"); build.setStatus("INDEXED");
        when(mapper.build("V1")).thenReturn(build);
        when(index.search(build, "付款金额", null, 8)).thenThrow(new IllegalStateException("timeout"));
        AgentRunState state = new AgentRunState();
        state.setReleaseVersion("V1"); state.setQuestion("付款金额");
        new SqlKnowledgeService(mapper, index).recall(state);
        assertTrue(state.getRetrievalFailed());
        assertEquals("paidAmount", state.getExactMetric());
        assertEquals("EXACT_ALIAS", state.getEvidence().getFirst().getSource());
        verify(mapper, never()).releaseEntries("candidate");
    }
}
