package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.integration.observability.ObservationContext;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.service.sql.SqlCatalogService;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;
import com.commerce.dataagent.service.sql.SqlValidationService;
import com.commerce.dataagent.domain.rule.sql.SqlPolicy;
import com.commerce.dataagent.domain.rule.sql.PublishedMetricPolicy;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Tool 申请/审核/执行与有限修复的只读观测投影，未知名称与候选正文零外发。 */
class ToolAndRepairObservabilityTest {

    private static final String SECRET = "SECRET_PROBE_71cd";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ObservationContext context = new ObservationContext(Set.of());
    private final ObservationRecorder recorder = new ObservationRecorder(context);
    private final Clock clock = Clock.systemUTC();
    private final AgentConversationMapper owners = mock(AgentConversationMapper.class);
    private final SqlCatalogService catalogs = mock(SqlCatalogService.class);
    private final SqlKnowledgeService knowledge = mock(SqlKnowledgeService.class);
    private final AgentRunState run = new AgentRunState();
    private final SqlCatalogSnapshot catalog = new SqlCatalogSnapshot("s", "v", "db",
            Map.of("a", Set.of("id"), "b", Set.of("id")), List.of(),
            Map.of("a", Map.of("id", "long"), "b", Map.of("id", "long")));

    @BeforeEach
    void setup() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "owner", "", List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
        AgentConversation conversation = new AgentConversation();
        conversation.setRunToken("run");
        when(owners.ownerId("owner")).thenReturn(0L);
        when(owners.owned(0, 0)).thenReturn(conversation);
        Mockito.doNothing().when(knowledge).recall(any());
        Mockito.doNothing().when(knowledge).verifySpace(any());

        run.setRunId("run");
        run.setOwnerName("owner");
        run.setOwnerId(0);
        run.setConversationId(0);
        run.setReleaseVersion("v");
        run.setSchemaVersion("s");
        run.setStartedNanos(System.nanoTime());
        run.setSqlAsOf(Instant.now());
        run.setQuestion("查询订单 " + SECRET);
        run.setResolved(new AgentConditions());
        run.setRoute(RouteDecision.QUERY);
        run.setOutputPreference(new OutputPreference(true, false, null));
        run.setSqlCatalog(catalog);
        SqlAgentTask task = new SqlAgentTask();
        task.setRunId("run");
        task.setReleaseVersion("v");
        task.setSchemaVersion("s");
        task.setAsOf(run.getSqlAsOf());
        task.setCatalog(catalog);
        run.setSqlTask(task);
        run.getSqlLoopState().setModelCallCount(1);
        run.getSqlToolState().setInitialInput(new SqlModelInput(2, task, catalog, List.of(),
                List.of(), List.of(), 10000, SqlLoopState.Phase.INITIAL, List.of(), List.of(), null));
    }

    @AfterEach
    void clear() {
        MDC.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void approvedToolWithEmptyRecallRecordsEmptyNotRejected() {
        when(knowledge.searchBusinessKnowledge(any(), any())).thenReturn(List.of());
        SqlToolRequest request = new SqlToolRequest("a", SqlToolRequest.BUSINESS,
                new SqlToolRequest.Arguments("实付", List.of("FIELD_DEFINITION"), 3, null, null));
        run.getSqlToolState().setPendingToolCalls(List.of(request));
        ExecuteRetrievalToolService service = new ExecuteRetrievalToolService(
                knowledge, catalogs, owners, clock, recorder);

        try (ObservationContext.ObservationScope ignored = context.start("req-tool", null, null)) {
            service.apply(run);
        }

        assertThat(run.getSqlLoopState().getTerminationReason()).isEqualTo("TOOL_NO_NEW_EVIDENCE");
        assertThat(recorder.spans()).extracting(ObservationRecorder.ObservationSpan::name)
                .containsExactly("tool.review", "tool.review", "tool.BUSINESS", "tool.terminated");
        ObservationRecorder.ObservationSpan execution = recorder.spans().stream()
                .filter(span -> span.name().equals("tool.BUSINESS")).findFirst().orElseThrow();
        assertThat(execution.attributes()).containsEntry("commerce.retrieval.source", "TOOL")
                .containsEntry("commerce.retrieval.domain", "BUSINESS")
                .containsEntry("commerce.outcome", "EMPTY")
                .containsEntry("commerce.result.count", 0);
        assertThat(JSON.writeValueAsString(recorder.spans())).doesNotContain(SECRET);
    }

    @Test
    void unknownToolNameIsReviewedAsRejectWithoutEchoingRawString() {
        SqlToolRequest forged = new SqlToolRequest("a", "evil_tool_" + SECRET,
                new SqlToolRequest.Arguments("实付", List.of("FIELD_DEFINITION"), 3, null, null));
        run.getSqlToolState().setPendingToolCalls(List.of(forged));
        ExecuteRetrievalToolService service = new ExecuteRetrievalToolService(
                knowledge, catalogs, owners, clock, recorder);

        try (ObservationContext.ObservationScope ignored = context.start("req-tool-reject", null, null)) {
            service.apply(run);
        }

        assertThat(recorder.spans()).extracting(ObservationRecorder.ObservationSpan::name)
                .contains("tool.review", "tool.terminated")
                .doesNotContain("tool.evil_tool_" + SECRET);
        assertThat(JSON.writeValueAsString(recorder.spans())).doesNotContain(SECRET);
    }

    @Test
    void validationAndRepairEventsExposeOnlyControlledProjection() {
        ValidateSqlService validate = new ValidateSqlService(new SqlValidationService(
                new SqlPolicy(), new PublishedMetricPolicy(), mock(AnalyticsMapper.class)), recorder);
        PrepareSqlRepairService repair = new PrepareSqlRepairService(clock, recorder);

        try (ObservationContext.ObservationScope ignored = context.start("req-repair", null, null)) {
            ValidateSqlService.reject(run, "SQL_REJECTED");
            validate.apply(run);
            repair.apply(run);
        }

        assertThat(recorder.spans()).extracting(ObservationRecorder.ObservationSpan::name)
                .contains("sql.validation");
        assertThat(JSON.writeValueAsString(recorder.spans())).doesNotContain(SECRET);
        assertThat(recorder.spans().get(0).attributes()).containsEntry("commerce.reason.code", "SQL_REJECTED");
    }
}
