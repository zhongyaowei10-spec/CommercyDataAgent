package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.vo.KnowledgeDraftVO;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;

/** 发布的完整性与租约使用真实 PG，生成模型为显式测试替身。 */
@SpringBootTest(classes=com.commerce.dataagent.CommerceApplication.class,properties={
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15439/commerce_agent_test",
        "spring.datasource.username=commerce_app","spring.datasource.password=app-test","commerce.knowledge.poll-delay=600000"})
@org.springframework.test.context.ActiveProfiles({"demo","knowledge-index-test","agent-model-test"})
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_VECTOR_IT",matches="true")
class PgPublicationSafetyTest {
    @Autowired KnowledgeDraftService drafts;
    @Autowired KnowledgeBuildService builds;
    @Autowired ReleaseActivationService activation;
    @Autowired KnowledgeMapper knowledge;
    @Autowired AnalyticsMapper analytics;
    @Autowired JdbcTemplate jdbc;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.commerce.dataagent.integration.vector.KnowledgeVectorIndex vectors;
    @BeforeEach void admin() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        analytics.switchActive("V1");
    }
    @AfterEach void restore() { org.mockito.Mockito.reset(vectors); analytics.switchActive("V1"); SecurityContextHolder.clearContext(); }
    private String indexed() {
        KnowledgeDraftVO draft=drafts.create();
        jdbc.update("UPDATE knowledge.knowledge_draft_entries SET enabled=false WHERE draft_id=? AND knowledge_type IN ('QUESTION_EXAMPLE','BUSINESS_ALIAS')",draft.getId());
        String version=builds.submit(draft.getId(),draft.getRevision()).getVersion();
        for(int i=0;i<100 && !"INDEXED".equals(knowledge.build(version).getStatus());i++) { builds.processNext(); }
        assertEquals("INDEXED",knowledge.build(version).getStatus());return version;
    }
    @Test void missingVectorCannotActivateEvenIfRepresentativeRecallSucceeds() {
        String version=indexed();
        jdbc.update("DELETE FROM knowledge.vectors_64 WHERE release_version=? AND entry_id=(SELECT max(entry_id) FROM knowledge.vectors_64 WHERE release_version=?)",version,version);
        assertThrows(RuntimeException.class,()->activation.activate(version));
        assertEquals("V1",analytics.activeVersion());
        assertNotNull(knowledge.build(version).getActivationError());
    }
    @Test void wrongContentDigestCannotActivate() {
        String version=indexed();
        jdbc.update("UPDATE knowledge.vectors_64 SET content_digest='wrong' WHERE release_version=?",version);
        assertThrows(RuntimeException.class,()->activation.activate(version));
        assertEquals("V1",analytics.activeVersion());
    }
    @Test void leaseReclaimRejectsOldCompletionAndDuplicateClaims() {
        KnowledgeDraftVO draft=drafts.create();
        String version=builds.submit(draft.getId(),draft.getRevision()).getVersion();
        assertEquals(1,knowledge.claim(version,"old"));
        assertEquals(0,knowledge.claim(version,"duplicate"));
        jdbc.update("UPDATE knowledge.knowledge_builds SET lease_until=CURRENT_TIMESTAMP-INTERVAL '1 minute' WHERE release_version=?",version);
        assertEquals(1,knowledge.claim(version,"new"));
        assertEquals(0,knowledge.finish(version,"old","INDEXED",1,null));
        assertEquals(1,knowledge.finish(version,"new","FAILED",0,"simulated crash"));
        assertEquals(version,builds.retry(version).getVersion());
        builds.processNext();
        assertEquals("INDEXED",knowledge.build(version).getStatus());
        assertEquals(3,knowledge.build(version).getAttempts());
    }
    @Test void competingActivationCannotBeOverwrittenAfterValidation() {
        String version=indexed();String competitor=indexed();
        org.mockito.Mockito.doAnswer(call->{
            Object result=call.callRealMethod();analytics.switchActive(competitor);return result;
        }).when(vectors).search(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyInt());
        assertThrows(RuntimeException.class,()->activation.activate(version));
        assertEquals(competitor,analytics.activeVersion());
        assertNotNull(knowledge.build(version).getActivationError());
    }
    @Test void changedModelCannotActivateOrOverwriteFrozenSpace() {
        String version=indexed();String space=knowledge.build(version).getSpaceId();
        org.mockito.Mockito.doReturn("changed-model").when(vectors).modelId();
        assertThrows(RuntimeException.class,()->activation.activate(version));
        assertEquals("V1",analytics.activeVersion());assertEquals(space,knowledge.build(version).getSpaceId());
    }
}
