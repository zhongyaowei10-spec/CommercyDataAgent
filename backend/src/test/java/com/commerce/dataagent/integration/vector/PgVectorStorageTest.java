package com.commerce.dataagent.integration.vector;

import com.commerce.dataagent.domain.dto.VectorSpace;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.mapper.vector.PgVectorMapper;
import com.commerce.dataagent.mapper.typehandler.PgVectorTypeHandler;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes=com.commerce.dataagent.CommerceApplication.class,properties={"spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_agent_test",
        "spring.datasource.username=commerce_app","spring.datasource.password=app-test","commerce.knowledge.poll-delay=600000"})
@org.springframework.test.context.ActiveProfiles({"demo","knowledge-index-test","agent-model-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_VECTOR_IT",matches="true")
@Transactional
class PgVectorStorageTest {
    @Autowired PgVectorMapper mapper;
    @Test void storesIdempotentlyAndUsesExactCosineWithStableTies() {
        VectorSpace space=VectorSpace.create("storage-test",64,"storage_test","BUSINESS");
        mapper.register(space);
        float[] first=new float[64];first[0]=1;
        float[] opposite=new float[64];opposite[0]=-1;
        for(String id:List.of("b","a","c")) {
            KnowledgeEntry entry=new KnowledgeEntry(id,"BUSINESS_ALIAS",id,"body","paidAmount",null,true);
            mapper.upsert(space,"V1",entry,"digest",id.equals("c")?opposite:first);
            mapper.upsert(space,"V1",entry,"digest",id.equals("c")?opposite:first);
        }
        assertEquals(3,mapper.inventory(space,"V1").size());
        List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> hits=mapper.search(space,"V1",null,first,10);
        assertEquals(List.of("a","b","c"),hits.stream().map(hit->hit.getEntryId()).toList());
        assertEquals(0.0,hits.getFirst().getDistance(),0.00001);
        assertEquals(1.0,hits.getFirst().getScore(),0.00001);
        assertEquals(2.0,hits.getLast().getDistance(),0.00001);
        assertEquals(-1.0,hits.getLast().getScore(),0.00001);
        assertEquals(2,mapper.search(space,"V1",null,first,2).size());
        assertTrue(mapper.search(space,"V2",null,first,10).isEmpty());
        assertTrue(mapper.search(space,"V1","FIELD_DEFINITION",first,10).isEmpty());
        assertTrue(mapper.search(VectorSpace.create("other-model",64,"storage_test","BUSINESS"),"V1",null,first,10).isEmpty());
        assertTrue(mapper.search(VectorSpace.create("storage-test",64,"evaluation_test","BUSINESS"),"V1",null,first,10).isEmpty());
        assertTrue(mapper.search(VectorSpace.create("storage-test",64,"storage_test","SCHEMA"),"V1",null,first,10).isEmpty());
    }
    @Test void rejectsInvalidVectorsBeforeBinding() {
        assertThrows(IllegalArgumentException.class,()->PgVectorTypeHandler.validate(new float[64],64));
        assertThrows(IllegalArgumentException.class,()->PgVectorTypeHandler.validate(new float[]{1},64));
        assertThrows(IllegalArgumentException.class,()->PgVectorTypeHandler.validate(new float[]{Float.NaN},1));
        assertThrows(IllegalArgumentException.class,()->PgVectorTypeHandler.validate(new float[]{Float.POSITIVE_INFINITY},1));
    }
}
