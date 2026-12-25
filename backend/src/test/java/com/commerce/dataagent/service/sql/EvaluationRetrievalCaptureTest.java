package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvaluationRetrievalCaptureTest {
    @Test void appliesKAndRecordsRawOrderingWithoutTrustingVectorBody() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex vectors = mock(KnowledgeVectorIndex.class);
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion("V1"); build.setStatus("INDEXED");
        when(mapper.releaseIndex("V1","embed",8,"knowledge")).thenReturn(build);
        when(vectors.modelId()).thenReturn("embed"); when(vectors.dimensions()).thenReturn(8);
        when(vectors.spaceId()).thenReturn("knowledge");
        KnowledgeEntry good = new KnowledgeEntry("A","METRIC_DEFINITION","实付","同版安全正文","paidAmount",null,true);
        KnowledgeEntry disabled = new KnowledgeEntry("B","METRIC_DEFINITION","停用","停用正文","paidAmount",null,false);
        when(mapper.releaseEntries("V1")).thenReturn(List.of(good, disabled));
        when(mapper.exactAliases(eq("V1"),anyString())).thenReturn(List.of(good));
        when(vectors.search(eq(build),anyString(),isNull(),eq(5))).thenReturn(List.of(
                hit("OLD","V0"),hit("B","V1"),hit("A","V1"),hit("A","V1"),hit("UNKNOWN","V1")));
        EvaluationRunContext context = new EvaluationRunContext();
        context.setTopK(5); context.setEmbeddingId("embed"); context.setEmbeddingDimensions(8);
        context.setKnowledgeIndexVersion("V1"); context.setKnowledgeSpaceId("knowledge");
        AgentRunState run = new AgentRunState();
        run.setQuestion("付款额"); run.setReleaseVersion("V1"); run.setTrial(true); run.setEvaluationContext(context);
        new SqlKnowledgeService(mapper,vectors).recall(run);
        verify(vectors).search(build,"付款额",null,5);
        assertFalse(run.getRetrievalFailed()); assertEquals(1,run.getEvidence().size());
        assertEquals("同版安全正文",run.getEvidence().getFirst().getBody());
        assertEquals(List.of("EXACT_ALIAS","VECTOR","MERGED"),
                context.getRetrievals().stream().map(EvaluationRetrievalTrace::getSource).toList());
        List<EvaluationRetrievedHit> raw = context.getRetrievals().get(1).getHits();
        assertEquals(List.of("WRONG_VERSION","UNAUTHORIZED_OR_DISABLED","ACCEPTED","DUPLICATE","UNAUTHORIZED_OR_DISABLED"),
                raw.stream().map(EvaluationRetrievedHit::getReason).toList());
        assertNull(raw.getFirst().getBody());
        assertEquals(3,raw.get(2).getRank());
        assertFalse(new tools.jackson.databind.json.JsonMapper().writeValueAsString(context).contains("伪造向量正文"));
    }

    @Test void ordinaryCallsKeepEightAndNoEvaluationContext() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex vectors = mock(KnowledgeVectorIndex.class);
        when(vectors.modelId()).thenReturn("embed"); when(vectors.dimensions()).thenReturn(8);
        when(vectors.spaceId()).thenReturn("knowledge");
        KnowledgeBuildPO build = new KnowledgeBuildPO();build.setVersion("V1");build.setStatus("INDEXED");
        when(mapper.releaseIndex("V1","embed",8,"knowledge")).thenReturn(build);
        when(mapper.exactAliases(anyString(),anyString())).thenReturn(List.of());
        when(mapper.releaseEntries("V1")).thenReturn(List.of());
        when(vectors.search(build,"问题",null,8)).thenReturn(List.of());
        AgentRunState run = new AgentRunState();run.setQuestion("问题");run.setReleaseVersion("V1");
        new SqlKnowledgeService(mapper,vectors).recall(run);
        assertNull(run.getEvaluationContext());
        verify(vectors).search(build,"问题",null,8);
    }

    @Test void toolUsesConfiguredKAndFailureIsNotReportedAsEmptyRecall() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex vectors = mock(KnowledgeVectorIndex.class);
        KnowledgeBuildPO build = new KnowledgeBuildPO();build.setVersion("V1");build.setStatus("INDEXED");
        when(vectors.modelId()).thenReturn("embed");when(vectors.dimensions()).thenReturn(8);
        when(vectors.spaceId()).thenReturn("knowledge");
        when(mapper.releaseIndex("V1","embed",8,"knowledge")).thenReturn(build);
        KnowledgeEntry a = new KnowledgeEntry("A","FIELD_DEFINITION","时间","同版时间","PAYMENT_OCCURRED_AT",null,true);
        KnowledgeEntry b = new KnowledgeEntry("B","FIELD_DEFINITION","金额","同版金额","EVENT_AMOUNT",null,true);
        when(mapper.releaseEntries("V1")).thenReturn(List.of(a,b));
        when(vectors.search(build,"时间","FIELD_DEFINITION",1)).thenReturn(List.of(hit("A","V1"),hit("B","V1")));
        EvaluationRunContext context = new EvaluationRunContext();
        context.setTopK(1);context.setEmbeddingId("embed");context.setEmbeddingDimensions(8);
        context.setKnowledgeIndexVersion("V1");context.setKnowledgeSpaceId("knowledge");
        SqlKnowledgeService service = new SqlKnowledgeService(mapper,vectors);
        com.commerce.dataagent.domain.dto.sql.SqlToolRequest.Arguments args =
                new com.commerce.dataagent.domain.dto.sql.SqlToolRequest.Arguments("时间",List.of("FIELD_DEFINITION"),3,null,null);
        assertEquals(1,service.searchBusinessKnowledge("V1",args,context).size());
        assertEquals("TOOL",context.getRetrievals().getFirst().getPhase());
        assertEquals("BEYOND_K",context.getRetrievals().getFirst().getHits().get(1).getReason());
        when(vectors.search(build,"时间","FIELD_DEFINITION",1)).thenThrow(new IllegalStateException("PRIVATE_BACKEND"));
        assertThrows(IllegalStateException.class,()->service.searchBusinessKnowledge("V1",args,context));
        EvaluationRetrievalTrace failed = context.getRetrievals().getLast();
        assertEquals("ERROR",failed.getStatus());
        assertEquals("RETRIEVAL_UNAVAILABLE",failed.getErrorCode());
        assertFalse(new tools.jackson.databind.json.JsonMapper().writeValueAsString(context).contains("PRIVATE_BACKEND"));
    }

    private KnowledgeSearchVO hit(String id,String version) {
        KnowledgeSearchVO hit = new KnowledgeSearchVO();
        hit.setEntryId(id); hit.setVersion(version); hit.setBody("伪造向量正文");hit.setScore(0.8);
        return hit;
    }
}
