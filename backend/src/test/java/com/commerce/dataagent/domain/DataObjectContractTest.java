package com.commerce.dataagent.domain;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.agent.AgentConditions;
import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeBuildVO;
import com.commerce.dataagent.domain.vo.KnowledgeEntryVO;
import com.commerce.dataagent.domain.vo.ReleaseActivationVO;
import java.util.ArrayList;
import java.util.List;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.apache.ibatis.reflection.factory.DefaultObjectFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 固定数据对象在框架边界上的契约，防止样板代码替换影响历史接口。 */
class DataObjectContractTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void preservesBooleanJsonPropertiesAndRequestDefaults() {
        AnalyticsQuery query = json.readValue("{\"compare\":true}", AnalyticsQuery.class);
        KnowledgeEntryVO entry = json.readValue("{\"enabled\":false}", KnowledgeEntryVO.class);
        ReleaseActivationVO activation = json.readValue("{\"active\":true}", ReleaseActivationVO.class);
        AgentConditions conditions = json.readValue(
                "{\"metric\":\"paidAmount\",\"compare\":true}", AgentConditions.class);

        assertTrue(query.getCompare());
        assertEquals("RECENT_7_DAYS", query.getPeriod());
        assertEquals("paidAmount", query.getMetric());
        assertEquals(50, query.getLimit());
        assertFalse(entry.getEnabled());
        assertTrue(activation.isActive());
        assertEquals("paidAmount", conditions.getMetric());
        assertTrue(conditions.getCompare());
        assertTrue(json.valueToTree(query).get("compare").asBoolean());
        assertFalse(json.valueToTree(entry).get("enabled").asBoolean());
        assertTrue(json.valueToTree(activation).get("active").asBoolean());
    }

    @Test
    void preservesMyBatisConstructionAndBeanPropertyCopying() {
        KnowledgeEntry entry = new DefaultObjectFactory().create(KnowledgeEntry.class);
        assertTrue(entry.getEnabled());
        SystemMetaObject.forObject(entry).setValue("enabled", false);
        KnowledgeEntryVO view = new KnowledgeEntryVO();
        BeanUtils.copyProperties(entry, view);
        assertFalse(view.getEnabled());

        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion("V-TEST");
        KnowledgeBuildVO buildView = new KnowledgeBuildVO();
        BeanUtils.copyProperties(build, buildView);
        assertEquals("V-TEST", buildView.getVersion());
        assertFalse(buildView.isActive());
    }

    @Test
    void preservesMutableCollectionOwnershipOfRunState() {
        List<String> mutable = new ArrayList<>();
        AgentRunState state = new AgentRunState();
        state.setPath(mutable);
        mutable.add("LOAD_CONTEXT");
        assertSame(mutable, state.getPath());
        assertEquals(List.of("LOAD_CONTEXT"), state.getPath());
    }

    @Test
    void doesNotExposeConversationLeaseTokenInToString() {
        AgentConversation conversation = new AgentConversation();
        conversation.setRunToken("private-lease-token");

        assertFalse(conversation.toString().contains("private-lease-token"));
    }
}
