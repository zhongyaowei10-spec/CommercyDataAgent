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

/** 真实 Milvus 持久索引测试，嵌入模型为确定性测试替身。 */
@SpringBootTest(classes=CommerceApplication.class,properties={
    "spring.datasource.url=jdbc:mysql://127.0.0.1:${COMMERCE_BUSINESS_MYSQL_PORT:13319}/commerce?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
    "spring.datasource.username=commerce","spring.datasource.password=commerce-test",
    "commerce.milvus.host=127.0.0.1","commerce.milvus.port=${COMMERCE_TEST_MILVUS_PORT:19549}","commerce.knowledge.poll-delay=600000"
})
@ActiveProfiles({"demo","agent-model-test","knowledge-index-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_AGENT_IT",matches="true")
class SqlMilvusIndexTest {
    @org.springframework.beans.factory.annotation.Value("${COMMERCE_TEST_MILVUS_PORT:19549}") int milvusPort;
    @Autowired SqlIndexService indexes;
    @Autowired SqlCatalogService catalog;
    @Autowired SqlSchemaVectorIndex vectors;
    @Autowired SqlIndexMapper mapper;
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @Test void preparedSchemaCanBeRecalledAfterAdapterReopenAndIsSeparateFromMetricCollection() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        SqlCatalogSnapshot snapshot=catalog.snapshot("V1");indexes.prepare("V1");
        assertTrue(indexes.ready(snapshot));assertFalse(indexes.recall(snapshot,"订单金额和库存流水").isEmpty());
        java.util.Map<String,Object> registered=mapper.index(snapshot.version(),"V1",vectors.modelId(),vectors.dimensions());
        KnowledgeBuildPO build=new KnowledgeBuildPO();build.setVersion((String)registered.get("index_version"));
        build.setModelId(vectors.modelId());build.setDimensions(vectors.dimensions());build.setCollectionName(vectors.collectionName());build.setStatus("INDEXED");
        io.milvus.client.MilvusServiceClient client=new io.milvus.client.MilvusServiceClient(io.milvus.param.ConnectParam.newBuilder().withHost("127.0.0.1").withPort(milvusPort).build());
        SqlSchemaVectorIndex reopened=new SqlSchemaVectorIndex(client,new TestKnowledgeEmbedding());
        try {
            List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> found=reopened.search(build,"订单库存",null,8);
            assertFalse(found.isEmpty());assertTrue(found.stream().allMatch(e->build.getVersion().equals(e.getVersion())));
            assertTrue(reopened.collectionName().startsWith("sql_"));
        } finally { reopened.close();client.close(); }
    }
}
