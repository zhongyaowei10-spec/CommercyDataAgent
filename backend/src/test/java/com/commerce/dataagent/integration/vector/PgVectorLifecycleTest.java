package com.commerce.dataagent.integration.vector;

import com.commerce.dataagent.domain.dto.VectorSpace;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.integration.embedding.TestKnowledgeEmbedding;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import com.commerce.dataagent.integration.evaluation.EvaluationVectorFactory;
import com.commerce.dataagent.mapper.vector.PgVectorMapper;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(classes=com.commerce.dataagent.CommerceApplication.class,properties={
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_agent_test",
        "spring.datasource.username=commerce_app","spring.datasource.password=app-test","commerce.knowledge.poll-delay=600000"})
@org.springframework.test.context.ActiveProfiles({"demo","knowledge-index-test","agent-model-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_VECTOR_IT",matches="true")
class PgVectorLifecycleTest {
    @Autowired PgVectorMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Test void partialBatchCrashResumesWithoutDuplicatesOrEmbeddingInsideTransaction() {
        KnowledgeEmbeddingModel embedding=spy(new TestKnowledgeEmbedding());
        AtomicInteger batches=new AtomicInteger();
        doAnswer(call->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            if(batches.incrementAndGet()==2) { throw new IllegalStateException("simulated crash"); }
            return call.callRealMethod();
        }).when(embedding).embed(anyList());
        KnowledgeVectorIndex index=new KnowledgeVectorIndex(mapper,embedding);
        List<KnowledgeEntry> entries=new ArrayList<>();
        for(int i=0;i<41;i++) { entries.add(new KnowledgeEntry("batch-"+i,"BUSINESS_ALIAS","经营问法"+i,"body","paidAmount",null,true)); }
        KnowledgeBuildPO build=new KnowledgeBuildPO();build.setVersion("BATCH-"+UUID.randomUUID());index.freeze(build,entries);
        assertThrows(IllegalStateException.class,()->index.build(build,entries));
        assertEquals(20,mapper.inventory(index.space(),build.getVersion()).size());
        reset(embedding);
        index.build(build,entries);index.build(build,entries);
        assertEquals(41,mapper.inventory(index.space(),build.getVersion()).size());
        index.verifyIntegrity(build,entries);
        assertFalse(new KnowledgeVectorIndex(mapper,new TestKnowledgeEmbedding()).search(build,"经营问法",null,8).isEmpty());
    }
    @Test void evaluationFactoryNeverReadsOnlineOrOtherNamespacesAndTypes() {
        EvaluationVectorFactory factory=new EvaluationVectorFactory(mapper,new TestKnowledgeEmbedding());
        KnowledgeVectorIndex first=factory.knowledge("isolation_a");
        KnowledgeVectorIndex other=factory.knowledge("isolation_b");
        KnowledgeVectorIndex online=new KnowledgeVectorIndex(mapper,new TestKnowledgeEmbedding());
        SqlSchemaVectorIndex schema=factory.schema("isolation_a");
        KnowledgeEntry entry=new KnowledgeEntry("same-id","BUSINESS_ALIAS","实付","body","paidAmount",null,true);
        KnowledgeBuildPO build=new KnowledgeBuildPO();build.setVersion("V1");first.freeze(build,List.of(entry));first.build(build,List.of(entry));
        assertEquals(1,first.search(build,"实付",null,8).size());
        assertTrue(mapper.inventory(other.space(),"V1").isEmpty());
        assertTrue(mapper.inventory(schema.space(),"V1").isEmpty());
        assertNotEquals(first.spaceId(),online.spaceId());
        assertThrows(RuntimeException.class,()->other.search(build,"实付",null,8));
        assertThrows(RuntimeException.class,()->schema.search(build,"实付",null,8));
    }
    @Test void missingDimensionFailsWithoutRuntimeDdlAndDatabaseFailureIsNotEmptyRecall() {
        KnowledgeEmbeddingModel embedding=mock(KnowledgeEmbeddingModel.class);
        when(embedding.modelId()).thenReturn("missing-dimension");when(embedding.dimensions()).thenReturn(63);
        KnowledgeVectorIndex index=new KnowledgeVectorIndex(mapper,embedding);
        KnowledgeBuildPO build=new KnowledgeBuildPO();build.setVersion("V1");build.setSpaceId(index.spaceId());build.setModelId(index.modelId());build.setDimensions(63);
        assertThrows(IllegalStateException.class,()->index.search(build,"实付",null,8));
        assertFalse(mapper.prepared("knowledge.vectors_63"));verify(embedding,never()).embed(anyString());
        PgVectorMapper broken=mock(PgVectorMapper.class);when(broken.prepared(anyString())).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("unavailable"));
        KnowledgeVectorIndex failed=new KnowledgeVectorIndex(broken,new TestKnowledgeEmbedding());
        build.setSpaceId(failed.spaceId());build.setModelId(failed.modelId());build.setDimensions(64);
        assertThrows(RuntimeException.class,()->failed.search(build,"实付",null,8));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.execute("CREATE TABLE knowledge.runtime_forbidden(id int)"));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE knowledge.vector_spaces SET algorithm='EXACT' WHERE namespace='online'"));
    }
    @Test void spaceIdentityIncludesEndpointDimensionNamespaceAndKind() {
        VectorSpace first=VectorSpace.create("model@endpoint-a",64,"online","BUSINESS");
        assertEquals(first,VectorSpace.create("model@endpoint-a",64,"online","BUSINESS"));
        assertNotEquals(first.id(),VectorSpace.create("model@endpoint-b",64,"online","BUSINESS").id());
        assertNotEquals(first.id(),VectorSpace.create("model@endpoint-a",1536,"online","BUSINESS").id());
        assertNotEquals(first.id(),VectorSpace.create("model@endpoint-a",64,"eval_test","BUSINESS").id());
        assertNotEquals(first.id(),VectorSpace.create("model@endpoint-a",64,"online","SCHEMA").id());
    }
}
