package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.integration.chat.SqlIntentModel;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 初始检索来源与当前/比较查询分别记录，数据库错误不泄漏 SQL 正文。 */
class RetrievalAndExecutionObservabilityTest {

    private static final String SECRET = "SECRET_PROBE_71cd";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ObservationContext context = new ObservationContext(Set.of());
    private final ObservationRecorder recorder = new ObservationRecorder(context);

    @AfterEach
    void clear() {
        MDC.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void initialBusinessAndSchemaRecallRecordSourceSpaceVersionAndCounts() {
        SqlCatalogService catalogs = mock(SqlCatalogService.class);
        SqlIndexService indexes = mock(SqlIndexService.class);
        SqlIntentModel model = mock(SqlIntentModel.class);
        SqlKnowledgeService knowledge = mock(SqlKnowledgeService.class);
        AnalyticsMapper analytics = mock(AnalyticsMapper.class);
        KnowledgeMapper released = mock(KnowledgeMapper.class);
        when(knowledge.spaceId()).thenReturn("biz-space");
        when(indexes.spaceId()).thenReturn("schema-space");
        when(catalogs.coverage()).thenReturn(List.of());
        when(analytics.rules(anyString())).thenReturn(List.of());
        when(released.releaseEntries(anyString())).thenReturn(List.of());
        when(indexes.recall(any(), anyString())).thenReturn(List.of(
                new KnowledgeEntry("t", "TABLE_DEFINITION", "title", "body " + SECRET, "q_orders", null, true)));
        SqlAgentTask task = new SqlValidationServiceTest().task();
        task.setQuestion("问题 " + SECRET);
        task.setCatalog(new SqlCatalogSnapshot("S1", "V1", "commerce_query",
                Map.of("q_orders", Set.of("id")), List.of(), Map.of("q_orders", Map.of("id", "bigint"))));
        when(model.generate(any())).thenReturn(new SqlValidationServiceTest().result("SELECT id FROM q_orders"));
        SqlAgentService service = new SqlAgentService(catalogs, indexes, model, knowledge, analytics, released, recorder);

        try (ObservationContext.ObservationScope ignored = context.start("req-recall", null, null)) {
            service.generate(task, new SqlLoopState(), new SqlToolState(), null);
        }

        List<ObservationRecorder.ObservationSpan> spans = recorder.spans().stream()
                .filter(span -> span.name().startsWith("retrieval.initial.")).toList();
        assertThat(spans).hasSize(2);
        ObservationRecorder.ObservationSpan business = spans.stream()
                .filter(span -> span.name().equals("retrieval.initial.business")).findFirst().orElseThrow();
        ObservationRecorder.ObservationSpan schema = spans.stream()
                .filter(span -> span.name().equals("retrieval.initial.schema")).findFirst().orElseThrow();
        assertThat(business.attributes()).containsEntry("commerce.retrieval.source", "INITIAL")
                .containsEntry("commerce.retrieval.domain", "BUSINESS")
                .containsEntry("commerce.space.id", "biz-space");
        assertThat(schema.attributes()).containsEntry("commerce.retrieval.source", "INITIAL")
                .containsEntry("commerce.retrieval.domain", "SCHEMA")
                .containsEntry("commerce.space.id", "schema-space")
                .containsEntry("commerce.result.count", 1);
        assertThat(JSON.writeValueAsString(spans)).doesNotContain(SECRET);
    }

    @Test
    void currentAndComparisonQueriesProduceSeparateSpansWithoutSqlText() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operator-a", "", List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AgentConversationMapper conversations = mock(AgentConversationMapper.class);
        when(conversations.ownerId("operator-a")).thenReturn(3L);
        com.commerce.dataagent.domain.entity.AgentConversation conversation =
                new com.commerce.dataagent.domain.entity.AgentConversation();
        conversation.setRunToken("run");
        when(conversations.owned(1, 3)).thenReturn(conversation);
        SqlCatalogService catalogs = mock(SqlCatalogService.class);
        ReadOnlyQueryClient client = mock(ReadOnlyQueryClient.class);
        SqlResult primary = new SqlResult(List.of(), List.of(List.of("ok")), false,
                Instant.parse("2026-12-24T00:00:00Z"), 3);
        SqlResult comparison = new SqlResult(List.of(), List.of(), true,
                Instant.parse("2026-12-24T00:00:00Z"), 2);
        when(client.execute(any(), anyLong())).thenReturn(primary, comparison);

        AgentRunState run = new AgentRunState();
        run.setOwnerName("operator-a");
        run.setOwnerId(3);
        run.setConversationId(1);
        run.setRunId("run");
        run.setStartedAt(Instant.now());
        run.setRoute(RouteDecision.QUERY);
        run.setSqlCandidate(new SqlCandidate());
        run.setValidatedSql(new ValidatedSql("SELECT " + SECRET + " FROM q_orders", List.of(), "commerce_query"));
        run.setComparisonSql(new ValidatedSql("SELECT " + SECRET + " FROM q_orders", List.of(), "commerce_query"));
        SqlExecutionService service = new SqlExecutionService(catalogs, client, Clock.systemUTC(), conversations, recorder);

        try (ObservationContext.ObservationScope ignored = context.start("req-query", null, null)) {
            service.execute(run);
        }

        assertThat(recorder.spans()).extracting(ObservationRecorder.ObservationSpan::name)
                .containsExactly("sql.query.current", "sql.query.comparison");
        assertThat(recorder.spans().get(0).attributes())
                .containsEntry("commerce.row.count", 1).containsEntry("commerce.truncated", false);
        assertThat(recorder.spans().get(1).attributes())
                .containsEntry("commerce.row.count", 0).containsEntry("commerce.truncated", true);
        assertThat(JSON.writeValueAsString(recorder.spans())).doesNotContain(SECRET);
    }

    @Test
    void sqlOnlyRouteNeverCallsExecutor() {
        ReadOnlyQueryClient client = mock(ReadOnlyQueryClient.class);
        com.commerce.dataagent.service.agent.ExecuteQueryService execute =
                new com.commerce.dataagent.service.agent.ExecuteQueryService(
                        new SqlExecutionService(mock(SqlCatalogService.class), client, Clock.systemUTC(),
                                mock(AgentConversationMapper.class), recorder));
        AgentRunState run = new AgentRunState();
        run.setRoute(RouteDecision.SQL_GENERATED);
        run.setOutputPreference(new OutputPreference(false, true, null));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> execute.apply(run))
                .isInstanceOf(IllegalStateException.class);
        assertThat(recorder.spans()).isEmpty();
    }
}
