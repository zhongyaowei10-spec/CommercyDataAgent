package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.config.AgentGraphConfiguration;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.agent.AgentRoutingRules;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import com.commerce.dataagent.domain.rule.sql.*;
import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.integration.chat.*;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.integration.evaluation.*;
import com.commerce.dataagent.integration.vector.*;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.mapper.evaluation.EvaluationAuditMapper;
import com.commerce.dataagent.mapper.evaluation.EvaluationBaselineFactsMapper;
import com.commerce.dataagent.mapper.evaluation.EvaluationReferenceMapper;
import com.commerce.dataagent.service.agent.*;
import com.commerce.dataagent.service.sql.*;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;

/** 一个服务端基线独立持有 MyBatis 与只读通道，复用现有 Graph 节点和校验器。 */
public final class EvaluationRuntimeService implements AutoCloseable {
    final EvaluationSessionProvider metadata;
    final EvaluationSessionProvider query;
    final EvaluationSessionProvider reference;
    final SqlCatalogService catalogs;
    final SqlIndexService indexes;
    final SqlKnowledgeService knowledge;
    final KnowledgeMapper knowledgeMapper;
    final AnalyticsMapper analytics;
    final AgentConversationMapper conversations;
    final ReadOnlyQueryClient client;
    final KnowledgeVectorIndex vectors;
    final SqlSchemaVectorIndex schemaVectors;
    private final ChatAgentModel chat;
    private final SqlIntentModel sqlModel;
    private final Clock clock;
    private final String modelId;

    public EvaluationRuntimeService(EvaluationRegistryProperties.Baseline settings, KnowledgeVectorIndex vectors,
            SqlSchemaVectorIndex schemaVectors, ChatAgentModel chat, SqlIntentModel sqlModel, Clock clock,
            String modelId, List<org.apache.ibatis.plugin.Interceptor> plugins) {
        this.vectors=vectors;this.schemaVectors=schemaVectors;this.chat=chat;this.sqlModel=sqlModel;this.clock=clock;this.modelId=modelId;
        List<Class<?>> mappers = List.of(EvaluationBaselineFactsMapper.class, EvaluationReferenceMapper.class,
                EvaluationAuditMapper.class, AnalyticsMapper.class, KnowledgeMapper.class,
                SqlCatalogMapper.class, SqlIndexMapper.class, AgentConversationMapper.class, AgentFilterMapper.class, SqlAuditMapper.class);
        metadata = new EvaluationSessionProvider(settings.getMetadataUrl(),settings.getMetadataUsername(),settings.getMetadataPassword(),mappers,plugins);
        EvaluationSessionProvider reader = null;
        EvaluationSessionProvider referenceReader = null;
        try {
            reader = new EvaluationSessionProvider(settings.getQueryUrl(),settings.getQueryUsername(),settings.getQueryPassword(),
                    List.of(EvaluationBaselineFactsMapper.class, com.commerce.dataagent.mapper.query.ReadOnlyQueryMapper.class),plugins);
            query = reader;
            referenceReader = new EvaluationSessionProvider(settings.getReferenceUrl()==null?settings.getQueryUrl():settings.getReferenceUrl(),
                    settings.getReferenceUsername(),settings.getReferencePassword(),
                    List.of(EvaluationBaselineFactsMapper.class,EvaluationReferenceMapper.class,com.commerce.dataagent.mapper.query.ReadOnlyQueryMapper.class),plugins);
            reference = referenceReader;
            client = new ReadOnlyQueryClient(true,settings.getQueryUrl(),settings.getQueryUsername(),settings.getQueryPassword(),settings.getMetadataUsername());
            SqlCatalogMapper catalogMapper = metadata.mapper(SqlCatalogMapper.class);
            catalogs = new SqlCatalogService(catalogMapper);
            indexes = new SqlIndexService(catalogs,catalogMapper,metadata.mapper(SqlIndexMapper.class),schemaVectors);
            knowledgeMapper = metadata.mapper(KnowledgeMapper.class);
            knowledge = new SqlKnowledgeService(knowledgeMapper,vectors);
            analytics = metadata.mapper(AnalyticsMapper.class);
            conversations = metadata.mapper(AgentConversationMapper.class);
        } catch (RuntimeException failure) {
            metadata.close();
            if (reader != null) { reader.close(); }
            if (referenceReader != null) { referenceReader.close(); }
            throw failure;
        }
    }

    public AgentRunState invoke(String question, AgentTurnRequest request, EvaluationRunContext context,
            Consumer<AgentRunState> onClaim) {
        String owner = KnowledgePermissions.requireAdmin();
        Long ownerId = conversations.ownerId(owner);
        if (ownerId == null) { throw new IllegalStateException("隔离基线缺少当前管理员身份。"); }
        new com.commerce.dataagent.domain.rule.agent.OutputPreferenceRules().validateRequest(request);
        AgentPersistenceService persistence = new AgentPersistenceService(conversations,
                new SqlAuditService(metadata.mapper(SqlAuditMapper.class),modelId));
        AgentConversation conversation = new AgentConversation();
        conversation.setOwnerId(ownerId);conversation.setMode("SQL");conversation.setInitialJson("{}");conversation.setConfirmedJson("{}");
        metadata.transaction(() -> { conversations.create(conversation); return null; });
        String token = UUID.randomUUID().toString();
        metadata.transaction(() -> persistence.claim(conversation.getId(),ownerId,token));
        AgentRunState run = new AgentRunState();
        run.setConversationId(conversation.getId());run.setOwnerId(ownerId);run.setOwnerName(owner);run.setRunId(token);
        run.setQuestion(question);run.setRequest(request);run.setTrial(true);run.setReleaseVersion(context.getRuleVersion());
        run.setSqlAsOf(context.getAsOf());run.setStartedAt(clock.instant());run.setStartedNanos(System.nanoTime());
        run.setConfirmed(new AgentConditions());run.setEvaluationContext(context);
        SqlAgentService sql = new SqlAgentService(catalogs,indexes,sqlModel,knowledge,analytics,knowledgeMapper);
        LoadContextService load = new LoadContextService(analytics);
        RecognizeIntentService recognize = new RecognizeIntentService(chat,clock);
        ResolveTaskService resolve = new ResolveTaskService(analytics,metadata.mapper(AgentFilterMapper.class),
                new AgentRoutingRules(new AnalyticsTimeRanges(clock)),clock);
        DelegateSqlAgentService delegate = new DelegateSqlAgentService(sql,catalogs,clock);
        ExecuteRetrievalToolService tools = new ExecuteRetrievalToolService(knowledge,catalogs,conversations,clock);
        ValidateSqlService validate = new ValidateSqlService(new SqlValidationService(new SqlPolicy(),new PublishedMetricPolicy(),analytics));
        PrepareSqlRepairService repair = new PrepareSqlRepairService(clock);
        ExecuteQueryService execute = new ExecuteQueryService(new SqlExecutionService(catalogs,client,clock,conversations));
        ComposeAnswerService compose = new ComposeAnswerService(analytics,knowledgeMapper,knowledge,chat,clock);
        SaveTurnService save = new SaveTurnService(persistence,clock);
        try {
            onClaim.accept(run);
            com.alibaba.cloud.ai.graph.CompiledGraph graph = AgentGraphConfiguration.compile(
                    bind(context,load::apply),bind(context,recognize::apply),bind(context,resolve::apply),
                    bind(context,new RetrieveKnowledgeService(knowledge)::apply),bind(context,delegate::apply),
                    bind(context,tools::apply),bind(context,validate::apply),bind(context,repair::apply),
                    bind(context,execute::apply),bind(context,compose::apply),
                    bind(context,s -> metadata.transaction(() -> { save.apply(s);return null; })));
            return AgentGraphConfiguration.invoke(graph,run);
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("隔离评测图初始化失败。");
        } finally {
            conversations.release(conversation.getId(),token);
        }
    }

    /**
     * 参考查询复用隔离事实库的只读事务与专用 Mapper，不经过网页连接或 Docker 命令。
     * 事实库与查询视图同源；执行前已由调用方完成静态只读策略与参数绑定校验。
     */
    public void validateReference(String sql,List<Object> parameters,String ruleVersion) {
        new com.commerce.dataagent.domain.rule.sql.SqlPolicy().validate(sql,catalogs.snapshot(ruleVersion),parameters);
    }
    public List<Map<String, Object>> referenceQuery(String sql, List<Object> parameters) {
        if (sql == null || sql.isBlank() || parameters == null) {
            throw new IllegalArgumentException("参考查询无效。");
        }
        return reference.readTransaction(() -> reference.mapper(EvaluationReferenceMapper.class)
                .execute(sql, new ArrayList<>(parameters)));
    }

    /** 读取隔离库中本轮 SQL 审计摘要，用于逐题报告追溯；不返回原始候选或失败修复反馈。 */
    public List<Map<String, Object>> audits(String agentRunId) {
        if (agentRunId == null || agentRunId.isBlank()) {
            return List.of();
        }
        return metadata.readTransaction(() -> metadata.mapper(EvaluationAuditMapper.class).audits(agentRunId));
    }

    public AgentTurnVO answer(AgentRunState run) {
        AgentConversationService reader = new AgentConversationService(conversations,
                new AgentPersistenceService(conversations), state -> state,clock);
        return reader.detail(run.getConversationId()).getTurns().getLast();
    }

    private Consumer<AgentRunState> bind(EvaluationRunContext context, Consumer<AgentRunState> node) {
        return state -> { state.setEvaluationContext(context); node.accept(state); };
    }

    @Override public void close() { metadata.close();query.close();reference.close(); }
}
