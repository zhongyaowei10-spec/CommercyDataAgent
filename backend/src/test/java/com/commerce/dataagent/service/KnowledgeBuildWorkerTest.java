package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KnowledgeBuildWorkerTest {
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
        new KnowledgeBuildWorker(mapper, index).runNext();
        verify(mapper).finish(eq("test-version"), anyString(), eq("FAILED"), eq(0), contains("失败"));
    }

    @Test
    void ignoresTaskAlreadyClaimedByAnotherWorker() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        when(mapper.nextBuild()).thenReturn("version");
        when(mapper.claim(eq("version"), anyString())).thenReturn(0);
        new KnowledgeBuildWorker(mapper, index).runNext();
        verifyNoInteractions(index);
    }
}
