package com.commerce.dataagent.service.sql;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.*;
import com.commerce.dataagent.domain.rule.sql.SqlProtocolRules;
import com.commerce.dataagent.domain.rule.sql.SqlLoopPolicy;
import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import com.commerce.dataagent.integration.chat.SqlIntentModel;
import com.commerce.dataagent.mapper.*;
import com.commerce.dataagent.service.sql.SqlKnowledgeService;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationEvidenceRecorder;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** 专业 SQL Agent：顺序同版 RAG 和生成，无执行器、会话存储或自行读取历史的能力。 */
@Service
public class SqlAgentService {
    private final SqlCatalogService catalogs;
    private final SqlIndexService indexes;
    private final SqlIntentModel model;
    private final SqlKnowledgeService knowledge;
    private final AnalyticsMapper analytics;
    private final KnowledgeMapper released;
    private final ObservationRecorder recorder;
    public SqlAgentService(SqlCatalogService catalogs,SqlIndexService indexes,SqlIntentModel model,
            SqlKnowledgeService knowledge,AnalyticsMapper analytics,KnowledgeMapper released) {
        this(catalogs, indexes, model, knowledge, analytics, released, null);
    }
    @Autowired
    public SqlAgentService(SqlCatalogService catalogs,SqlIndexService indexes,SqlIntentModel model,
            SqlKnowledgeService knowledge,AnalyticsMapper analytics,KnowledgeMapper released,
            ObservationRecorder recorder) {
        this.catalogs=catalogs;this.indexes=indexes;this.model=model;this.knowledge=knowledge;this.analytics=analytics;this.released=released;
        this.recorder=recorder;
    }
    /** 每次委派最多调用一次模型。工具和修复回边由主图决定。 */
    public SqlAgentResult generate(SqlAgentTask task, SqlLoopState loop, SqlToolState tools,
                                   SqlValidationFeedback feedback) {
        return generate(task, loop, tools, feedback, null);
    }

    public SqlAgentResult generate(SqlAgentTask task, SqlLoopState loop, SqlToolState tools,
                                   SqlValidationFeedback feedback, EvaluationRunContext evaluation) {
        long started = System.nanoTime();
        try {
            if (!SqlLoopPolicy.canGenerate(loop)) {
                return response(SqlGenerationStatus.FAILURE, "SQL_PHASE_INVALID", List.of());
            }
            if (loop.getPhase() == SqlLoopState.Phase.INITIAL) {
                SqlAgentResult early = prepareContext(task, tools, evaluation);
                if (early != null) {
                    return early;
                }
            }
            SqlModelInput initial = tools.getInitialInput();
            if (!Objects.equals(task.getBusinessSpaceId(),knowledge.spaceId()) || !Objects.equals(task.getSchemaSpaceId(),indexes.spaceId())) {
                return response(SqlGenerationStatus.FAILURE,"RETRIEVAL_SPACE_CHANGED",List.of());
            }
            if (initial == null || !Objects.equals(initial.task().getRunId(), task.getRunId())
                    || !Objects.equals(initial.task().getReleaseVersion(), task.getReleaseVersion())
                    || !Objects.equals(initial.task().getSchemaVersion(), task.getSchemaVersion())
                    || !Objects.equals(initial.task().getAsOf(), task.getAsOf())) {
                return response(SqlGenerationStatus.FAILURE, "SQL_CONTEXT_INVALID", List.of());
            }
            long remaining = task.getRemainingMillis() - (System.nanoTime() - started) / 1_000_000;
            if (remaining < 1000) {
                return response(SqlGenerationStatus.FAILURE, "BUDGET_EXHAUSTED", List.of());
            }
            SqlModelInput.RepairContext repair = null;
            if (loop.getPhase() == SqlLoopState.Phase.REPAIR) {
                if (feedback == null || !feedback.getRepairable() || loop.getPreviousCandidate() == null) {
                    return response(SqlGenerationStatus.FAILURE, "SQL_CONTEXT_INVALID", List.of());
                }
                repair = new SqlModelInput.RepairContext(loop.getPreviousCandidate(), feedback);
            }
            SqlCatalogSnapshot visible = initial.catalog();
            if (tools.getAdditionalCatalog() != null) {
                visible = tools.getAdditionalCatalog();
            }
            List<KnowledgeEntry> documents = new ArrayList<>(initial.knowledge());
            documents.addAll(tools.getAdditionalEvidence());
            SqlAgentTask bounded = modelTask(initial.task(), visible, remaining);
            SqlModelInput input = new SqlModelInput(2, bounded, visible, initial.rules(),
                    List.copyOf(documents), initial.coverage(), remaining, loop.getPhase(),
                    loop.getPhase() == SqlLoopState.Phase.INITIAL ? initial.allowedTools() : List.of(),
                    List.copyOf(tools.getToolResults()), repair);
            if (evaluation != null) {
                List<KnowledgeEntry> business = new ArrayList<>();
                List<KnowledgeEntry> schema = new ArrayList<>();
                for (KnowledgeEntry entry : input.knowledge()) {
                    if (Set.of("TABLE_DEFINITION", "RELATION_DEFINITION").contains(entry.getKnowledgeType())) {
                        schema.add(entry);
                    } else {
                        business.add(entry);
                    }
                }
                EvaluationEvidenceRecorder.entries(evaluation, "BUSINESS", loop.getPhase().name(), "FINAL_CONTEXT",
                        task.getQuestion(), evaluation.getTopK(), task.getReleaseVersion(), business);
                EvaluationEvidenceRecorder.entries(evaluation, "SCHEMA", loop.getPhase().name(), "FINAL_CONTEXT",
                        task.getQuestion(), evaluation.getTopK(), task.getReleaseVersion(), schema);
                JsonMapper snapshotJson = JsonMapper.builder().build();
                List<KnowledgeEntry> projections = List.of(new KnowledgeEntry("CATALOG-"+input.catalog().version(),
                        "CATALOG_PROJECTION","授权目录",snapshotJson.writeValueAsString(input.catalog()),
                        input.catalog().version(),null,true));
                EvaluationEvidenceRecorder.entries(evaluation,"SCHEMA",loop.getPhase().name(),"CATALOG_PROJECTION",
                        task.getQuestion(),evaluation.getTopK(),task.getSchemaVersion(),projections);
                List<KnowledgeEntry> ruleContext = new ArrayList<>();
                for (AnalyticsRule rule : input.rules()) {
                    ruleContext.add(new KnowledgeEntry("RULE-"+rule.getMetricId(),"METRIC_RULE",rule.getLabel(),
                            snapshotJson.writeValueAsString(rule),rule.getMetricId(),null,true));
                }
                EvaluationEvidenceRecorder.entries(evaluation,"BUSINESS",loop.getPhase().name(),"RULE_SNAPSHOT",
                        task.getQuestion(),evaluation.getTopK(),task.getReleaseVersion(),ruleContext);
            }
            return generateOnce(input, loop, tools);
        } catch (IllegalArgumentException invalid) {
            return response(SqlGenerationStatus.FAILURE, "SQL_MODEL_FORMAT", List.of());
        } catch (RuntimeException unavailable) {
            return response(SqlGenerationStatus.FAILURE, "SQL_GENERATION_UNAVAILABLE", List.of());
        }
    }

    private SqlAgentResult generateOnce(SqlModelInput input, SqlLoopState loop, SqlToolState tools) {
        loop.setModelCallCount(loop.getModelCallCount() + 1);
        SqlAgentResult result = model.generate(input);
        SqlProtocolRules.validateModelResult(result);
        if (result.getStatus() == SqlGenerationStatus.NEED_TOOL && input.allowedTools().isEmpty()) {
            loop.setTerminationReason("TOOL_ROUND_EXCEEDED");
            return response(SqlGenerationStatus.FAILURE, "TOOL_ROUND_EXCEEDED", List.of());
        }
        if (result.getStatus() == SqlGenerationStatus.READY) {
            loop.setGenerationCount(loop.getGenerationCount() + 1);
        }
        // 保持模型原始响应不变，避免下一次校验将服务端证据误判为模型伪造。
        return result.withEvidence(new ArrayList<>(tools.getEvidence()));
    }

    /** 返回提前结束的结果，准备成功时将有界输入存入本轮工作区。 */
    private SqlAgentResult prepareContext(SqlAgentTask task, SqlToolState tools, EvaluationRunContext evaluation) {
        SqlProtocolRules.validateTask(task);
        task.setBusinessSpaceId(knowledge.spaceId());
        task.setSchemaSpaceId(indexes.spaceId());
        com.commerce.dataagent.domain.rule.sql.SqlFilterPolicy.validateFields(task);
        catalogs.verifyPhysical(task.getCatalog());
        String metric=task.getConditions().getMetric();
        List<SqlCoverage> coverage=new ArrayList<>();Set<String> complete=new HashSet<>();
        for(Map<String,Object> row:catalogs.coverage()) {
            String domain=String.valueOf(row.get("domain_code"));boolean valid=Boolean.TRUE.equals(row.get("history_complete"));
            coverage.add(new SqlCoverage(domain,valid));if(valid){complete.add(domain);}
        }
        // 依赖由结构化目标决定；否定提及的业务词不构成查询目标。
        Set<String> required=new LinkedHashSet<>(task.getRequiredFacts());
        if("conversionRate".equals(metric)){required.add("VISIT_HISTORY");}
        if("profit".equals(metric)){required.add("COST_HISTORY");}
        if(Set.of("repeatPurchase","newCustomers","returningCustomers").contains(String.valueOf(metric))){required.add("PAYMENT_HISTORY");}
        if(!complete.containsAll(required)){return response(SqlGenerationStatus.MISSING_DATA,"DATA_COVERAGE",new ArrayList<>(required));}
        if(metric!=null && (task.getConditions().getRangeStart()==null || task.getConditions().getRangeEnd()==null)) {
            return response(SqlGenerationStatus.CLARIFY,null,List.of("time"));
        }
        List<AnalyticsRule> rules=analytics.rules(task.getReleaseVersion());
        if(metric!=null) {
            boolean found=false;for(AnalyticsRule rule:rules){if(metric.equals(rule.getMetricId())){found=true;}}
            if(!found){return response(SqlGenerationStatus.CLARIFY,null,List.of("metric"));}
        }
        AgentRunState recall=new AgentRunState();recall.setReleaseVersion(task.getReleaseVersion());recall.setQuestion(task.getQuestion());
        recall.setEvaluationContext(evaluation);
        ObservationRecorder.SpanHandle businessSpan = recorder == null ? null : recorder.start(
                "retrieval.initial.business", "INTERNAL",
                Map.of("commerce.retrieval.source", "INITIAL",
                        "commerce.retrieval.domain", "BUSINESS",
                        "commerce.retrieval.method", "EXACT_OR_VECTOR"));
        if (businessSpan != null) {
            businessSpan.setAttribute("commerce.space.id", knowledge.spaceId());
            businessSpan.setAttribute("commerce.release.version", task.getReleaseVersion());
        }
        try {
            knowledge.recall(recall);
        } finally {
            if (businessSpan != null) {
                businessSpan.setAttribute("commerce.result.count", recall.getEvidence().size());
                businessSpan.setOutcome(recall.getRetrievalFailed() ? "FAILED" : "SUCCESS");
                if (recall.getRetrievalFailed()) { businessSpan.setErrorCode("RETRIEVAL_UNAVAILABLE"); }
                businessSpan.close();
            }
        }
        Set<String> selected=new LinkedHashSet<>();List<KnowledgeEntry> documents=new ArrayList<>();
        ObservationRecorder.SpanHandle schemaSpan = recorder == null ? null : recorder.start(
                "retrieval.initial.schema", "INTERNAL",
                Map.of("commerce.retrieval.source", "INITIAL",
                        "commerce.retrieval.domain", "SCHEMA",
                        "commerce.retrieval.method", "PGVECTOR"));
        if (schemaSpan != null) {
            schemaSpan.setAttribute("commerce.space.id", indexes.spaceId());
            schemaSpan.setAttribute("commerce.schema.version", task.getSchemaVersion());
        }
        try {
            List<KnowledgeEntry> recalled = evaluation == null ? indexes.recall(task.getCatalog(), task.getQuestion())
                    : indexes.recall(task.getCatalog(), task.getQuestion(), evaluation);
            if (schemaSpan != null) {
                schemaSpan.setAttribute("commerce.result.count", recalled.size());
                schemaSpan.setOutcome("SUCCESS");
            }
            for(KnowledgeEntry entry:recalled) {
                if(task.getCatalog().tables().containsKey(entry.getTargetId())) { selected.add(entry.getTargetId());documents.add(entry); }
            }
        } catch(RuntimeException unavailable) {
            recall.setRetrievalFailed(true);
            if (schemaSpan != null) { schemaSpan.markError("RETRIEVAL_UNAVAILABLE"); }
        } finally {
            if (schemaSpan != null) { schemaSpan.close(); }
        }
        if(recall.getRetrievalFailed() && (metric==null || !metric.equals(recall.getExactMetric()))) {
            return response(SqlGenerationStatus.FAILURE,"RETRIEVAL_UNAVAILABLE",List.of());
        }
        List<KnowledgeEntry> definitions=released.releaseEntries(task.getReleaseVersion());
        boolean metricDefinition=metric==null;
        for(AnalyticsRule rule:rules){if(Objects.equals(metric,rule.getMetricId())){metricDefinition=true;}}
        for(KnowledgeEntry entry:definitions) {
            boolean relevant=false;
            for(AgentEvidenceVO evidence:recall.getEvidence()) { if(entry.getEntryId().equals(evidence.getEntryId())) { relevant=true;break; } }
            if(metric!=null && metric.equals(entry.getTargetId()) && "METRIC_DEFINITION".equals(entry.getKnowledgeType())) { relevant=true;metricDefinition=true; }
            for(AnalyticsRule rule:rules) {
                if(Objects.equals(metric,rule.getMetricId()) && "FIELD_DEFINITION".equals(entry.getKnowledgeType())
                    && (Objects.equals(entry.getTargetId(),rule.getTimeField()) || Objects.equals(entry.getTargetId(),rule.getValueField()))) { relevant=true; }
            }
            if(relevant && documents.size()<24){documents.add(entry);}
        }
        if(!metricDefinition){return response(SqlGenerationStatus.FAILURE,"KNOWLEDGE_INCOMPLETE",List.of());}
        if(metric!=null) {
            // 由当前发布口径证明的事件模型补必要关联，不从原问题猜表。
            selected.add("q_order_events");
            for(AnalyticsRule rule:rules) {
                if(metric.equals(rule.getMetricId()) && ("ORDER_CREATED_AT".equals(rule.getTimeField()) || task.getConditions().getSkuId()!=null
                    || task.getConditions().getCategoryId()!=null || task.getConditions().getGroupBy()!=null || "quantity".equals(metric))) {
                    selected.add("q_orders");selected.add("q_order_items");
                }
            }
        }
        for(SqlTaskFilter filter:task.getFilters()){selected.add(filter.getField().split("\\.")[0]);}
        if(selected.isEmpty() || !task.getCatalog().tables().keySet().containsAll(selected)){return response(SqlGenerationStatus.CLARIFY,null,List.of("businessObject"));}
        Set<String> connected=new LinkedHashSet<>(selected);
        for(String source:selected){for(String target:selected){connected.addAll(path(source,target,task.getCatalog().relations()));}}
        Map<String,Set<String>> tables=new LinkedHashMap<>();Map<String,Map<String,String>> types=new LinkedHashMap<>();int count=0;
        for(String table:connected){tables.put(table,task.getCatalog().tables().get(table));types.put(table,task.getCatalog().types().get(table));count+=tables.get(table).size();}
        if(tables.size()>12 || count>150){return response(SqlGenerationStatus.CLARIFY,null,List.of("scope"));}
        List<SqlRelation> relations=new ArrayList<>();for(SqlRelation relation:task.getCatalog().relations()){
            if(tables.containsKey(relation.sourceTable()) && tables.containsKey(relation.targetTable())){relations.add(relation);}
        }
        SqlCatalogSnapshot catalog=new SqlCatalogSnapshot(task.getSchemaVersion(),task.getReleaseVersion(),task.getCatalog().schema(),tables,relations,types,
                task.getCatalog().database(),task.getCatalog().dialect(),task.getCatalog().queryContractVersion());
        tools.setInitialInput(new SqlModelInput(2, modelTask(task, catalog, task.getRemainingMillis()),
                catalog, List.copyOf(rules), List.copyOf(documents), List.copyOf(coverage),
                task.getRemainingMillis(), SqlLoopState.Phase.INITIAL,
                List.of(SqlToolRequest.BUSINESS, SqlToolRequest.SCHEMA), List.of(), null));
        List<AgentEvidenceVO> evidence = new ArrayList<>(recall.getEvidence());
        for (KnowledgeEntry document : documents) {
            if ("TABLE_DEFINITION".equals(document.getKnowledgeType())) {
                evidence.add(knowledge.evidence(document, task.getReleaseVersion(), "SQL_SCHEMA_PGVECTOR"));
            }
        }
        tools.setEvidence(evidence);
        return null;
    }

    /** 模型只接收本轮有界目录，完整授权快照保留在主流程用于独立校验。 */
    private SqlAgentTask modelTask(SqlAgentTask original,SqlCatalogSnapshot catalog,long remaining) {
        SqlAgentTask task=new SqlAgentTask();task.setProtocolVersion(original.getProtocolVersion());task.setRunId(original.getRunId());
        task.setQuestion(original.getQuestion());task.setGoal(original.getGoal());task.setConditions(com.commerce.dataagent.domain.rule.agent.AgentRoutingRules.copy(original.getConditions()));
        task.setFilters(new ArrayList<>(original.getFilters()));task.setRequiredFacts(new ArrayList<>(original.getRequiredFacts()));
        task.setReleaseVersion(original.getReleaseVersion());task.setSchemaVersion(original.getSchemaVersion());task.setAsOf(original.getAsOf());
        task.setBusinessSpaceId(original.getBusinessSpaceId());task.setSchemaSpaceId(original.getSchemaSpaceId());
        task.setRemainingMillis(remaining);task.setCatalog(catalog);task.setHistory(new ArrayList<>(original.getHistory()));return task;
    }
    private SqlAgentResult response(SqlGenerationStatus status,String code,List<String> missing) {
        SqlAgentResult result=new SqlAgentResult();result.setProtocolVersion(2);result.setStatus(status);result.setFailureCode(code);result.setMissingFields(missing);return result;
    }
    /** 目录关联补全：寻找视图之间的最短已声明关联路径，为 SQL 生成提供必要连接表。 */
    private List<String> path(String from,String to,List<SqlRelation> relations) {
        Deque<List<String>> queue=new ArrayDeque<>();queue.add(List.of(from));Set<String> visited=new HashSet<>();visited.add(from);
        while (!queue.isEmpty()) {
            List<String> path=queue.removeFirst();String last=path.getLast();if (last.equals(to)) { return path; }
            for (SqlRelation relation:relations) {
                String next=last.equals(relation.sourceTable()) ? relation.targetTable() : last.equals(relation.targetTable()) ? relation.sourceTable() : null;
                if (next!=null && visited.add(next)) { List<String> copy=new ArrayList<>(path);copy.add(next);queue.addLast(copy); }
            }
        }
        return List.of();
    }
}
