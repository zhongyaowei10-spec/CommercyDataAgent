package com.commerce.dataagent.service.business;

import com.commerce.dataagent.CommerceApplication;
import com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.integration.embedding.TestKnowledgeEmbedding;
import com.commerce.dataagent.integration.vector.SqlSchemaVectorIndex;
import com.commerce.dataagent.mapper.SqlIndexMapper;
import com.commerce.dataagent.service.sql.SqlCatalogService;
import com.commerce.dataagent.service.sql.SqlIndexService;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

/** 真实 pgvector 持久索引测试，嵌入模型为确定性测试替身。 */
@SpringBootTest(classes=CommerceApplication.class,properties={
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_agent_test",
    "spring.datasource.username=commerce_app","spring.datasource.password=app-test","commerce.knowledge.poll-delay=600000"
})
@ActiveProfiles({"demo","agent-model-test","knowledge-index-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_VECTOR_IT",matches="true")
class SqlPgVectorIndexTest {
    @Autowired SqlIndexService indexes;
    @Autowired com.commerce.dataagent.mapper.vector.PgVectorMapper pgVectors;
    @Autowired SqlCatalogService catalog;
    @Autowired SqlSchemaVectorIndex vectors;
    @Autowired SqlIndexMapper mapper;
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @Test void preparedSchemaCanBeRecalledAfterAdapterReopenAndIsSeparateFromMetricCollection() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        SqlCatalogSnapshot snapshot=catalog.snapshot("V1");indexes.prepare("V1");
        assertTrue(indexes.ready(snapshot));assertFalse(indexes.recall(snapshot,"订单金额和库存流水").isEmpty());
        java.util.Map<String,Object> registered=mapper.index(snapshot.version(),"V1",vectors.modelId(),vectors.dimensions(),vectors.spaceId());
        KnowledgeBuildPO build=new KnowledgeBuildPO();build.setVersion((String)registered.get("index_version"));
        build.setModelId(vectors.modelId());build.setDimensions(vectors.dimensions());build.setSpaceId(vectors.spaceId());build.setStatus("INDEXED");
        SqlSchemaVectorIndex reopened=new SqlSchemaVectorIndex(pgVectors,new TestKnowledgeEmbedding());
        try {
            List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> found=reopened.search(build,"订单库存",null,8);
            assertFalse(found.isEmpty());assertTrue(found.stream().allMatch(e->build.getVersion().equals(e.getVersion())));
            assertEquals("SCHEMA",reopened.space().kind());
        } finally { /* 无独立向量连接，重开只复用持久身份。 */ }
    }
}
