package com.commerce.dataagent.service.sql;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.integration.chat.SqlIntentModel;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;
import com.commerce.dataagent.mapper.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SqlAgentServiceTest {
    @Test void typedGoalAndFrozenVersionDriveRecallWithoutQuestionRegex() {
        SqlCatalogService catalogs=mock(SqlCatalogService.class);SqlIndexService indexes=mock(SqlIndexService.class);
        SqlIntentModel model=mock(SqlIntentModel.class);SqlKnowledgeService knowledge=mock(SqlKnowledgeService.class);
        AnalyticsMapper analytics=mock(AnalyticsMapper.class);KnowledgeMapper released=mock(KnowledgeMapper.class);
        SqlAgentTask task=new SqlValidationServiceTest().task();
        com.commerce.dataagent.domain.entity.KnowledgeEntry entry=new com.commerce.dataagent.domain.entity.KnowledgeEntry();entry.setTargetId("q_orders");
        when(indexes.recall(any(),anyString())).thenReturn(List.of(entry));
        task.setCatalog(new SqlCatalogSnapshot("S1","V1","commerce_query",Map.of("q_orders",Set.of("id"),"q_unused",Set.of("id")),List.of(),Map.of("q_orders",Map.of("id","bigint"),"q_unused",Map.of("id","bigint"))));
        SqlAgentResult ready=new SqlValidationServiceTest().result("SELECT id FROM q_orders");
        when(model.generate(any())).thenReturn(ready);
        SqlAgentService service=new SqlAgentService(catalogs,indexes,model,knowledge,analytics,released);
        SqlToolState tools = new SqlToolState();
        SqlLoopState loop = new SqlLoopState();
        assertEquals(SqlGenerationStatus.READY, service.generate(task, loop, tools, null).getStatus());
        loop.setPhase(SqlLoopState.Phase.REPAIR);
        loop.setRepairCount(1);
        loop.setPreviousCandidate(ready.getCandidate());
        SqlValidationFeedback feedback = new SqlValidationFeedback();
        feedback.setRepairable(true);
        feedback.setErrorCode("ALIAS_REFERENCE");
        assertEquals(SqlGenerationStatus.READY, service.generate(task, loop, tools, feedback).getStatus());
        assertEquals(2, loop.getModelCallCount());
        assertEquals(2, loop.getGenerationCount());
        verify(knowledge).recall(any());
        verify(indexes).recall(any(), anyString());
        assertTrue(task.getCatalog().tables().containsKey("q_unused"));
        verify(analytics).rules("V1");verify(model, times(2)).generate(argThat(input -> input.protocolVersion() == 2 && input.catalog().tables().size() == 1 && input.task().getReleaseVersion().equals("V1") && input.task().getQuestion().contains("不查利润") && input.task().getCatalog().tables().keySet().equals(Set.of("q_orders"))));
        task.getConditions().setMetric("paidAmount");
        assertEquals(SqlGenerationStatus.CLARIFY,service.generate(task, new SqlLoopState(), new SqlToolState(), null).getStatus());
        task.getConditions().setMetric("conversionRate");
        assertEquals(SqlGenerationStatus.MISSING_DATA,service.generate(task, new SqlLoopState(), new SqlToolState(), null).getStatus());
        verify(model, times(2)).generate(any());
    }
}
