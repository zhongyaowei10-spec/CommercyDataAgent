package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SqlRetrievalTest {
    @Test
    void trustsOnlyPublishedContentAndFiltersBeforeLimiting() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        SqlKnowledgeService service = new SqlKnowledgeService(mapper, index);
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion("v");
        build.setStatus("INDEXED");
        when(mapper.releaseIndex("v", null, 0, null)).thenReturn(build);
        List<String> types = List.of("BUSINESS_ALIAS","METRIC_DEFINITION","QUESTION_EXAMPLE","FIELD_DEFINITION");
        List<KnowledgeEntry> entries = new ArrayList<>();
        List<KnowledgeSearchVO> hits = new ArrayList<>();
        for (String id : List.of("old","forged","0","1","2","3")) {
            KnowledgeSearchVO hit = new KnowledgeSearchVO();
            hit.setVersion(id.equals("old") ? "other" : "v");
            hit.setEntryId(id);
            hit.setBody("untrusted");
            hits.add(hit);
        }
        for (int i = 0; i < types.size(); i++) {
            entries.add(new KnowledgeEntry(String.valueOf(i), types.get(i), "title","published","metric","private",true));
        }
        entries.add(new KnowledgeEntry("old", types.getFirst(),"old","old","metric",null,true));
        when(mapper.exactAliases("v","实付")).thenReturn(List.of(entries.getFirst()));
        when(mapper.releaseEntries("v")).thenReturn(entries);
        when(index.search(eq(build),eq("实付"),nullable(String.class),anyInt())).thenReturn(hits);
        List<KnowledgeEntry> result = service.searchBusinessKnowledge("v",
                new SqlToolRequest.Arguments("实付", types, 5, null, null));
        assertEquals(4, result.size());
        for (KnowledgeEntry entry : result) {
            assertEquals("published", entry.getBody());
            assertNull(entry.getExpectedIntent());
        }
        assertEquals(3, service.searchBusinessKnowledge("v",
                new SqlToolRequest.Arguments("实付", types, null, null, null)).size());
        assertEquals("3", service.searchBusinessKnowledge("v",
                new SqlToolRequest.Arguments("实付", List.of("FIELD_DEFINITION"), 1, null, null)).getFirst().getEntryId());
    }

    @Test
    void failedIndexDoesNotReturnPartialAliasResults() {
        KnowledgeMapper mapper = mock(KnowledgeMapper.class);
        KnowledgeVectorIndex index = mock(KnowledgeVectorIndex.class);
        when(mapper.exactAliases("v", "实付")).thenReturn(List.of(
                new KnowledgeEntry("a", "BUSINESS_ALIAS", "实付", "body", "metric", null, true)));
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion("v");
        build.setStatus("INDEXED");
        when(mapper.releaseIndex("v", null, 0, null)).thenReturn(build);
        when(index.search(eq(build), eq("实付"), eq("BUSINESS_ALIAS"), anyInt()))
                .thenThrow(new IllegalStateException("index unavailable"));
        SqlKnowledgeService service = new SqlKnowledgeService(mapper, index);
        SqlToolRequest.Arguments args = new SqlToolRequest.Arguments("实付", List.of("BUSINESS_ALIAS"), 1, null, null);
        assertThrows(IllegalStateException.class, () -> service.searchBusinessKnowledge("v", args));
        verify(mapper, never()).releaseEntries(anyString());
    }

    @Test
    void projectsOnlyVisibleRelationKeysWithoutQueryingDatabase() {
        SqlCatalogMapper mapper = mock(SqlCatalogMapper.class);
        SqlCatalogService service = new SqlCatalogService(mapper);
        SqlRelation relation = new SqlRelation("a", List.of("id"), "b", List.of("aid"), "1:N");
        SqlCatalogSnapshot full = new SqlCatalogSnapshot("s","v","db",
                Map.of("a", Set.of("id"), "b", Set.of("aid","name")), List.of(relation),
                Map.of("a", Map.of("id","long"),"b",Map.of("aid","long","name","text")));
        SqlCatalogSnapshot limited = service.describeAuthorizedSchema(full,
                new SqlToolRequest.Arguments(null,null,null,List.of("a","b"),List.of("a.id","b.name")));
        assertEquals(Map.of("name","text"), limited.types().get("b"));
        assertTrue(limited.relations().isEmpty());
        assertEquals(full, service.describeAuthorizedSchema(full,
                new SqlToolRequest.Arguments(null,null,null,List.of("a","b"),List.of())));
        verifyNoInteractions(mapper);
    }
}
