package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AgentTurn;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.rule.sql.SqlPolicy;
import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import com.commerce.dataagent.integration.chat.SqlIntentModel;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.mapper.AgentConversationMapper;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** 现有Graph中的SQL分支，身份由会话入口和执行前双重检查。 */
@Service
public class SqlAgentService {
    private final SqlCatalogService catalogs;
    private final SqlIndexService indexes;
    private final SqlIntentModel model;
    private final SqlPolicy policy;
    private final ReadOnlyQueryClient client;
    private final AgentConversationMapper conversations;
    private final AnalyticsMapper analytics;
    private final Clock clock;
    private final com.commerce.dataagent.domain.rule.sql.PublishedMetricPolicy metrics;
    private final com.commerce.dataagent.mapper.SqlCatalogMapper catalogMapper;
    private final com.commerce.dataagent.mapper.KnowledgeMapper knowledge;
    private final JsonMapper json=JsonMapper.builder().build();

    public SqlAgentService(SqlCatalogService catalogs,SqlIndexService indexes,SqlIntentModel model,SqlPolicy policy,
            ReadOnlyQueryClient client,AgentConversationMapper conversations,AnalyticsMapper analytics,Clock clock,
            com.commerce.dataagent.domain.rule.sql.PublishedMetricPolicy metrics,com.commerce.dataagent.mapper.SqlCatalogMapper catalogMapper,com.commerce.dataagent.mapper.KnowledgeMapper knowledge) {
        this.catalogs=catalogs;this.indexes=indexes;this.model=model;this.policy=policy;
        this.client=client;this.conversations=conversations;this.analytics=analytics;this.clock=clock;this.metrics=metrics;this.catalogMapper=catalogMapper;this.knowledge=knowledge;
    }
    /** 模式能力查询：判断独立只读执行器是否启用，不触发索引构建或 SQL 执行。 */
    public boolean enabled() { return client.available(); }
    /** SQL 状态读取：返回启用状态、目录索引就绪情况及业务时刻，供界面决定可用入口。 */
    public Map<String,Object> status() {
        AnalyticsPermissions.requireOperatorOrAdmin();
        if (!enabled()) { return Map.of("enabled",false,"ready",false,"asOf",clock.instant().toString()); }
        try { return Map.of("enabled",true,"ready",indexes.ready(catalogs.snapshot(analytics.activeVersion())),"asOf",clock.instant().toString()); }
        catch (RuntimeException notReady) { return Map.of("enabled",true,"ready",false,"asOf",clock.instant().toString()); }
    }
    /** 索引准备入口：显式准备当前生效规则绑定的 SQL 目录索引，普通提问不隐式构建。 */
    public void prepareActive() { indexes.prepare(analytics.activeVersion()); }
    /** 发布准备：为候选绑定当前兼容目录并准备索引，验证通过前不切换正式生效指针。 */
    public void prepareRelease(String candidate,String current) {
        if (enabled()) { catalogMapper.bind(candidate,current);indexes.prepare(candidate); }
    }

    /** SQL 检索节点：固定本轮目录和截止时刻，检查数据覆盖并召回有界表列上下文，供候选生成使用。 */
    public void recall(AgentRunState run) {
        if (run.getSqlAsOf()==null) { run.setSqlAsOf(run.getStartedAt()); }
        try {
            if (!enabled()) { throw new IllegalStateException("SQL模式未启用。"); }
            SqlCatalogSnapshot full=catalogs.snapshot(run.getReleaseVersion()); run.setSchemaVersion(full.version());
            catalogs.verifyPhysical(full);
            String requestedFacts=run.getQuestion().replaceAll("(?:不是|并非|不算|无需(?:计算)?|不需要(?:计算)?|不计算|不查(?:询)?)(?:经营)?利润","")
                .replaceAll("利润(?:不查|不计算|无需计算)","");
            if (requestedFacts.contains("转化率") || requestedFacts.contains("利润")) {
                run.setRoute(RouteDecision.MISSING_DATA);run.setMessage("缺少访问/会话数据或成本数据，无法计算该指标。");return;
            }
            if (run.getQuestion().matches(".*(新客|老客|新老客|复购|首次购买).*")) {
                boolean complete=false;
                for (Map<String,Object> coverage:catalogs.coverage()) {
                    if ("PAYMENT_HISTORY".equals(coverage.get("domain_code")) && Boolean.TRUE.equals(coverage.get("history_complete"))) { complete=true; }
                }
                if (!complete) {
                    run.setRoute(RouteDecision.MISSING_DATA);run.setMessage("购买历史完整性未知，无法可靠识别新老客或复购客户。");return;
                }
            }
            List<KnowledgeEntry> found=indexes.recall(full,run.getQuestion());
            Set<String> selected=seedTables(run.getQuestion());
            if (selected.isEmpty()) {
                for (AgentTurn previous:conversations.recentTurns(run.getConversationId())) {
                    AgentRunState state=json.readValue(previous.getSnapshotJson(),AgentRunState.class);
                    if (state.getSqlCatalog()!=null) { selected.addAll(state.getSqlCatalog().tables().keySet()); break; }
                }
            }
            for (KnowledgeEntry entry:found) {
                if (full.tables().containsKey(entry.getTargetId()) && selected.size()<8) { selected.add(entry.getTargetId()); }
                AgentEvidenceVO e=new AgentEvidenceVO();e.setEntryId(entry.getEntryId());e.setKnowledgeType(entry.getKnowledgeType());
                e.setTitle(entry.getTitle());e.setBody(entry.getBody());e.setTargetId(entry.getTargetId());e.setVersion(run.getReleaseVersion());e.setSource("SQL_SCHEMA_MILVUS");run.getEvidence().add(e);
            }
            if (selected.isEmpty()) { run.setRoute(RouteDecision.CLARIFY);run.setMessage("请说明要查询的业务对象和统计范围。");return; }
            Set<String> connected=new LinkedHashSet<>(selected);
            for (String source:selected) { for (String target:selected) { connected.addAll(path(source,target,full.relations())); } }
            Map<String,Set<String>> tables=new LinkedHashMap<>();Map<String,Map<String,String>> types=new LinkedHashMap<>();int columns=0;
            for (String table:connected) {
                if (full.tables().containsKey(table)) { tables.put(table,full.tables().get(table)); types.put(table,full.types().get(table));columns+=full.tables().get(table).size(); }
            }
            if (tables.size()>12 || columns>150) { run.setRoute(RouteDecision.CLARIFY);run.setMessage("查询涉及的业务过多，请缩小范围。");return; }
            List<SqlRelation> relations=new ArrayList<>();
            for (SqlRelation relation:full.relations()) {
                if (tables.containsKey(relation.sourceTable()) && tables.containsKey(relation.targetTable())) { relations.add(relation); }
            }
            run.setSqlCatalog(new SqlCatalogSnapshot(full.version(),full.ruleVersion(),full.schema(),tables,relations,types));
        } catch (RuntimeException unavailable) { failure(run,"SCHEMA_UNAVAILABLE","SQL目录或索引暂不可用，请准备索引或稍后重试。"); }
    }

    /** SQL 解析节点：组合有界历史、已确认条件及同版知识调用模型，只把候选写入本轮状态。 */
    public void parse(AgentRunState run) {
        if (run.getRoute()!=null || run.getFailureCode()!=null) { return; }
        try {
            int remaining=45-(int)com.commerce.dataagent.domain.rule.agent.AgentRunTiming.elapsedMillis(run,clock)/1000;
            if (remaining<=5) { throw new IllegalStateException("本轮预算已耗尽。"); }
            Map<String,Object> context=new LinkedHashMap<>();context.put("dashboard",run.getConfirmed());
            List<Map<String,Object>> previous=new ArrayList<>();
            for (AgentTurn turn:conversations.recentTurns(run.getConversationId())) {
                AgentRunState state=json.readValue(turn.getSnapshotJson(),AgentRunState.class);
                Map<String,Object> item=new LinkedHashMap<>();item.put("question",turn.getQuestion());item.put("status",turn.getStatus());
                if (state.getSqlCandidate()!=null) { item.put("context",state.getSqlCandidate().getContext());item.put("calculation",state.getSqlCandidate().getCalculation()); }
                previous.add(item);
            }
            Collections.reverse(previous);context.put("history",previous);context.put("coverage",catalogs.coverage());
            context.put("publishedRules",analytics.rules(run.getReleaseVersion()));
            List<KnowledgeEntry> definitions=new ArrayList<>();
            for (KnowledgeEntry entry:knowledge.releaseEntries(run.getReleaseVersion())) {
                if (definitions.size()>=30) { break; }
                if ("METRIC_DEFINITION".equals(entry.getKnowledgeType()) || "FIELD_DEFINITION".equals(entry.getKnowledgeType())
                        || ("BUSINESS_ALIAS".equals(entry.getKnowledgeType()) && run.getQuestion().contains(entry.getTitle()))) { definitions.add(entry); }
            }
            context.put("releasedKnowledge",definitions);
            List<String> knowledge=new ArrayList<>();
            for (AgentEvidenceVO evidence:run.getEvidence()) { knowledge.add(evidence.getBody()); }
            run.setSqlCandidate(model.generate(new SqlModelInput(run.getQuestion(),run.getSqlAsOf(),context,run.getSqlCatalog(),knowledge,Math.min(30,remaining-5))));
        } catch (RuntimeException unavailable) { failure(run,"MODEL_UNAVAILABLE","SQL候选生成暂不可用，请重试。"); }
    }

    /** SQL 路由节点：校验模型路线、完整 SQL 和已发布指标口径，只有通过校验才允许进入查询分支。 */
    public void validate(AgentRunState run) {
        if (run.getFailureCode()!=null) { run.setRoute(RouteDecision.RETRYABLE_FAILURE);return; }
        if (run.getRoute()!=null) { return; }
        SqlCandidate candidate=run.getSqlCandidate();
        if (candidate==null || !Set.of("QUERY","CLARIFY","EXPLAIN","MISSING_DATA").contains(String.valueOf(candidate.getRoute()))) {
            failure(run,"MODEL_FORMAT","SQL候选格式无效，请重试。");return;
        }
        if (!"QUERY".equals(candidate.getRoute())) {
            run.setRoute(RouteDecision.valueOf(candidate.getRoute()));
            run.setMessage(candidate.getMessage()==null ? "请补充查询对象、日期或计算口径。" : candidate.getMessage().substring(0,Math.min(1000,candidate.getMessage().length())));return;
        }
        try {
            if (candidate.getCalculation()!=null && candidate.getCalculation().length()>2000) { throw new IllegalArgumentException("计算口径过长。"); }
            if (candidate.getContext()!=null && candidate.getContext().length()>2000) { throw new IllegalArgumentException("会话条件过长。"); }
            run.setValidatedSql(policy.validate(candidate.getSql(),run.getSqlCatalog(),candidate.getParameters()));
            if ((run.getQuestion().contains("销售额") && !run.getQuestion().matches(".*(实付|退款|净收款).*"))
                    || (run.getQuestion().contains("退款率") && !run.getQuestion().matches(".*(金额|订单|队列|分母).*"))) { throw new IllegalArgumentException("请明确统计口径或分母。"); }
            // 发布指标先证明AST契约，模型声明本身不能作为授权。
            validateMetrics(run);
            run.setRoute(RouteDecision.QUERY);
        } catch (IllegalArgumentException rejected) {
            run.setValidatedSql(null);run.setRoute(RouteDecision.CLARIFY);run.setFailureCode("SQL_REJECTED");
            run.setMessage("查询未通过SQL或口径校验，请缩小范围或明确统计口径。");
        }
    }

    /** 口径校验：按当前固定规则识别指标及最长业务别名，并要求 SQL 候选提供可证明的逐列声明。 */
    private void validateMetrics(AgentRunState run) {
        SqlCandidate candidate=run.getSqlCandidate();
        if (candidate.getMetricChecks()==null) { throw new IllegalArgumentException("指标声明缺失。"); }
        Set<String> expected=new LinkedHashSet<>();
        String[][] builtInTerms={{"实付订单数","paidOrders"},{"支付订单数","paidOrders"},{"付款订单数","paidOrders"},
            {"实付金额","paidAmount"},{"付款金额","paidAmount"},{"退款金额","refundAmount"},{"销量","quantity"},{"实付","paidAmount"}};
        Map<String,Set<String>> aliases=new LinkedHashMap<>();
        for (String[] term:builtInTerms) { aliases.computeIfAbsent(term[0],key->new LinkedHashSet<>()).add(term[1]); }
        Set<String> published=new LinkedHashSet<>();
        for (com.commerce.dataagent.domain.entity.AnalyticsRule rule:analytics.rules(run.getReleaseVersion())) {
            published.add(rule.getMetricId());
            for (String output:run.getValidatedSql().outputs()) { if (output.equalsIgnoreCase(rule.getMetricId())) { expected.add(rule.getMetricId()); } }
        }
        for (KnowledgeEntry entry:knowledge.releaseEntries(run.getReleaseVersion())) {
            if ("BUSINESS_ALIAS".equals(entry.getKnowledgeType()) && run.getQuestion().contains(entry.getTitle()) && published.contains(entry.getTargetId())) {
                aliases.computeIfAbsent(entry.getTitle(),key->new LinkedHashSet<>()).add(entry.getTargetId());
            }
        }
        // 术语和同版别名统一按最长匹配，避免“实付订单数”又命中短别名“实付”。
        List<String> titles=new ArrayList<>(aliases.keySet());titles.sort(Comparator.comparingInt(String::length).reversed());
        String remainingQuestion=run.getQuestion();
        for (String title:titles) {
            if (!title.isBlank() && remainingQuestion.contains(title)) {
                Set<String> targets=aliases.get(title);
                if (targets.size()>1) { throw new IllegalArgumentException("业务别名存在歧义。"); }
                expected.addAll(targets);remainingQuestion=remainingQuestion.replace(title,"");
            }
        }
        Set<String> declared=new LinkedHashSet<>();
        for (SqlMetricCheck check:candidate.getMetricChecks()) {
            if (check.getEnd()==null || check.getEnd().isAfter(run.getSqlAsOf())) { throw new IllegalArgumentException("指标区间不能超出统计截止时点。"); }
            declared.add(check.getMetric());
        }
        if (!declared.containsAll(expected)) { throw new IllegalArgumentException("SQL指标与提问或已发布别名不一致。"); }
        if (!declared.isEmpty()) { metrics.validate(candidate,analytics.rules(run.getReleaseVersion())); }
    }

    /** SQL 执行节点：再次核对身份和目录，在剩余预算内调用独立只读执行器并保存本轮结果快照。 */
    public void execute(AgentRunState run) {
        try {
            if (!AnalyticsPermissions.requireOperator().equals(run.getOwnerName())) { throw new org.springframework.security.access.AccessDeniedException("会话身份已变化。"); }
            if (com.commerce.dataagent.domain.rule.agent.AgentRunTiming.elapsedMillis(run,clock)/1000>=40) { throw new IllegalStateException("本轮预算已耗尽。"); }
            catalogs.verifyPhysical(run.getSqlCatalog());
            SqlResult result=client.execute(run.getValidatedSql(),45000-com.commerce.dataagent.domain.rule.agent.AgentRunTiming.elapsedMillis(run,clock));
            run.setSqlResult(withUnits(result,run.getSqlCandidate()));
        } catch (org.springframework.security.access.AccessDeniedException denied) { throw denied; }
        catch (RuntimeException unavailable) { failure(run,"QUERY_UNAVAILABLE","SQL查询失败或超时，请显式重试。"); }
    }

    /** 结果组装：保留 JDBC 真实列类型，补充受限单位说明；已证明的发布指标单位覆盖模型建议。 */
    private SqlResult withUnits(SqlResult result,SqlCandidate candidate) {
        Map<String,String> units=new LinkedHashMap<>();
        if (candidate.getColumns()!=null) {
            for (SqlColumn column:candidate.getColumns()) {
                if (column!=null && column.name()!=null && column.unit()!=null
                        && Set.of("CNY","元","单","件","人","%","比例","小时","分钟","秒","天").contains(column.unit())) {
                    units.put(column.name().toLowerCase(Locale.ROOT),column.unit());
                }
            }
        }
        // 已证明的发布指标覆盖模型单位；类型始终使用 JDBC 的真实元数据。
        for (SqlMetricCheck check:candidate.getMetricChecks()) {
            String unit=switch (check.getMetric()) {
                case "paidAmount","refundAmount" -> "CNY";
                case "paidOrders" -> "单";
                case "quantity" -> "件";
                default -> null;
            };
            if (unit!=null) { units.put(check.getColumn().toLowerCase(Locale.ROOT),unit); }
        }
        List<SqlColumn> columns=new ArrayList<>();
        for (SqlColumn column:result.columns()) {
            columns.add(new SqlColumn(column.name(),column.type(),units.get(column.name().toLowerCase(Locale.ROOT))));
        }
        return new SqlResult(List.copyOf(columns),result.rows(),result.truncated(),result.executedAt(),result.durationMs());
    }

    /** SQL 答案节点：根据实际返回行数、截断状态或同版口径组织说明，不重新执行候选 SQL。 */
    public void compose(AgentRunState run) {
        if (run.getRoute()==RouteDecision.QUERY && run.getSqlResult()!=null) {
            run.setMessage("查询成功，返回"+run.getSqlResult().rows().size()+"行"+(run.getSqlResult().truncated() ? "；结果已截断，请缩小范围。" : "。"));
        }
        if (run.getRoute()==RouteDecision.EXPLAIN) {
            run.setMessage("口径采用已发布规则 "+run.getReleaseVersion()+"，目录 "+run.getSchemaVersion()+"；时间按北京时间半开区间解释。"+analytics.rules(run.getReleaseVersion()));
        }
    }
    /** 失败路由写入：记录受控错误码及可重试路线，供统一的答案和保存节点处理。 */
    private void failure(AgentRunState run,String code,String message) { run.setFailureCode(code);run.setRoute(RouteDecision.RETRYABLE_FAILURE);run.setMessage(message); }
    /** 目录范围提示：由问题中的业务对象选择初始视图集合，最终权限仍以已发布目录为准。 */
    private Set<String> seedTables(String question) {
        Set<String> result=new LinkedHashSet<>();
        if (question.matches(".*(库存|预占|可售|补货|盘点).*")) { result.addAll(List.of("q_skus","q_inventory_movements")); }
        if (question.matches(".*(商品|规格|SKU).*")) { result.addAll(List.of("q_products","q_skus","q_order_items")); }
        if (question.matches(".*(品类|分类).*")) { result.addAll(List.of("q_categories","q_order_items")); }
        if (question.matches(".*(客户|新客|老客|复购).*")) { result.addAll(List.of("q_customers","q_orders","q_order_events")); }
        if (question.matches(".*(退款|售后).*")) { result.addAll(List.of("q_order_refunds","q_refund_attempts","q_order_events","q_orders","q_order_items")); }
        if (question.matches(".*(支付|实付|销量|付款|成交|净收款|客单价).*")) { result.addAll(List.of("q_order_events","q_orders","q_order_items")); }
        if (question.matches(".*(支付|付款).*失败.*") || question.contains("支付尝试")) { result.add("q_payment_attempts"); }
        if (question.matches(".*(发货|收货|履约).*")) { result.addAll(List.of("q_order_shipments","q_orders","q_order_status_history")); }
        if (question.contains("订单")) { result.add("q_orders"); }
        return result;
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
