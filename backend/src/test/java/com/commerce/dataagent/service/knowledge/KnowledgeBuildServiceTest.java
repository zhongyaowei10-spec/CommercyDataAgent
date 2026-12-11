package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KnowledgeBuildServiceTest {
    @Test
    void persistsIndexedCountForSuccessfullyBuiltEntries() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion("test-version");
        List<KnowledgeEntry> entries = List.of(new KnowledgeEntry(), new KnowledgeEntry());
        when(mapper.nextBuild()).thenReturn("test-version");
        when(mapper.claim(eq("test-version"), anyString())).thenReturn(1);
        when(mapper.build("test-version")).thenReturn(build);
        when(mapper.releaseEntries("test-version")).thenReturn(entries);

        new KnowledgeBuildService(mapper, mock(KnowledgeDraftService.class), index, mock(AnalyticsMapper.class)).processNext();

        verify(index).build(build, entries);
        verify(mapper).finish(eq("test-version"), anyString(), eq("INDEXED"), eq(2), isNull());
    }

    @Test
    void leavesPersistenceAndIndexUntouchedWhenNoTaskIsPending() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);

        new KnowledgeBuildService(mapper, mock(KnowledgeDraftService.class), index, mock(AnalyticsMapper.class)).processNext();

        verify(mapper).nextBuild();
        verifyNoMoreInteractions(mapper);
        verifyNoInteractions(index);
    }

    @Test
    void persistsFailedStateWhenVectorServiceThrows() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion("test-version");
        when(mapper.nextBuild()).thenReturn("test-version");
        when(mapper.claim(eq("test-version"), anyString())).thenReturn(1);
        when(mapper.build("test-version")).thenReturn(build);
        doThrow(new IllegalStateException("failure")).when(index).build(eq(build), anyList());
        new KnowledgeBuildService(mapper, mock(KnowledgeDraftService.class), index, mock(AnalyticsMapper.class)).processNext();
        verify(mapper).finish(eq("test-version"), anyString(), eq("FAILED"), eq(0), contains("失败"));
    }

    @Test
    void ignoresTaskAlreadyClaimedByAnotherWorker() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        when(mapper.nextBuild()).thenReturn("version");
        when(mapper.claim(eq("version"), anyString())).thenReturn(0);
        new KnowledgeBuildService(mapper, mock(KnowledgeDraftService.class), index, mock(AnalyticsMapper.class)).processNext();
        verifyNoInteractions(index);
    }
}
