package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.rule.agent.*;
import com.commerce.dataagent.mapper.*;
import java.time.Clock;
import java.util.*;
import org.springframework.stereotype.Service;
/** 确定性合并任务和输出选项，只在业务分支固定规则版本。 */
@Service
public class ResolveTaskService {
    private final AnalyticsMapper analytics;
    private final AgentFilterMapper filters;
    private final AgentRoutingRules rules;
    private final Clock clock;
    public ResolveTaskService(AnalyticsMapper analytics, AgentFilterMapper filters, AgentRoutingRules rules, Clock clock) {
        this.analytics=analytics;this.filters=filters;this.rules=rules;this.clock=clock;
    }
    public void apply(AgentRunState run) {
        if (run.getFailureCode() != null) { return; }
        ChatIntentResult intent = run.getChatIntent();
        try {
            ChatProtocolRules.validate(intent);
            if (intent.getAction() == ChatAction.CHAT) { run.setRoute(RouteDecision.CHAT); run.setReleaseVersion(null); return; }
            if (!run.getTrial()) {
                String current = analytics.activeVersion();
                if (run.getRetryOf() != null && run.getRetryReleaseVersion() != null && !run.getRetryReleaseVersion().equals(current)) {
                    run.setFailureCode("RULE_VERSION_CHANGED");
                    run.setRoute(RouteDecision.CLARIFY);
                    run.setMessage("规则已更新，请重新提问。");
                    return;
                }
                run.setReleaseVersion(current);
            }
            if (run.getReleaseVersion() == null) { throw new IllegalStateException("缺少规则版本。"); }
            try {
                if(intent.getAction()==ChatAction.EXPLAIN){run.setOutputPreference(null);}
                else if(run.getRetryOf()==null || run.getOutputPreference()==null){run.setOutputPreference(new OutputPreferenceRules().resolve(run.getRequest(),intent,intent.getConditionPatch().getNewTopic() ? null : run.getPendingPreference()));}
            }
            catch (IllegalArgumentException conflict) { run.setRoute(RouteDecision.CLARIFY);run.setPendingFields(List.of("outputPreference"));run.setMessage("请确认仅生成 SQL 还是执行查询。");return; }
            if (run.getSqlAsOf() == null) { run.setSqlAsOf(run.getStartedAt()); }
            if (run.getRetryOf() == null || run.getResolved() == null) {
                ConditionPatch patch = intent.getConditionPatch();
                AgentConditions base = patch.getNewTopic() ? new AgentConditions() : (run.getDraft() == null ? run.getConfirmed() : run.getDraft());
                AgentIntentCandidate values = patch.getValues();
                values.setOverrides(new ArrayList<>(patch.getChangedFields())); values.getOverrides().remove("filters");
                values.setIntent(null);
                resolveFilters(values);
                AgentRoutingRules frozenRules=new AgentRoutingRules(new com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges(Clock.fixed(run.getSqlAsOf(),java.time.ZoneOffset.UTC)));
                AgentConditions merged = frozenRules.merge(base,values);
                if(merged.getRangeEnd()!=null && merged.getRangeEnd().isAfter(run.getSqlAsOf())){merged.setRangeEnd(run.getSqlAsOf());}
                for (String cleared : patch.getClearedFields()) { clear(merged,cleared); }
                if (patch.getChangedFields().contains("filters")) { merged.setFilters(new ArrayList<>(patch.getFilters())); }
                rules.validateConditions(merged); run.setResolved(merged);
            }
            if (intent.getAction() == ChatAction.EXPLAIN) { run.setRoute(RouteDecision.EXPLAIN); return; }
            run.setPendingFields(new ArrayList<>(intent.getMissingFields()));
            if (intent.getAction() == ChatAction.CLARIFY || !run.getPendingFields().isEmpty()) {
                run.setRoute(RouteDecision.CLARIFY); run.setMessage("请补充"+String.join("、",run.getPendingFields())+"；销售额请确认统计口径。");return;
            }
            run.setRoute(RouteDecision.QUERY);
        } catch (IllegalArgumentException invalid) {
            run.setRoute(RouteDecision.CLARIFY);run.setMessage("日期、筛选或协议无效，请重新说明。");
        } catch (RuntimeException failure) {
            run.setRoute(RouteDecision.RETRYABLE_FAILURE);run.setFailureCode("RULES_UNAVAILABLE");run.setMessage("规则暂不可用，请重试。");
        }
    }
    private void resolveFilters(AgentIntentCandidate values) {
        if (values.getOverrides().contains("category")) {
            if (values.getCategoryName() != null) { List<Long> ids=filters.categories(values.getCategoryName());if(ids.size()!=1){throw new IllegalArgumentException("品类不唯一。");}values.setCategoryId(ids.getFirst()); }
            if (values.getCategoryId()!=null && !filters.categoryExists(values.getCategoryId())) { throw new IllegalArgumentException("品类不存在。"); }
        }
        if (values.getOverrides().contains("sku")) {
            if (values.getSkuName()!=null) { List<Long> ids=filters.skus(values.getSkuName());if(ids.size()!=1){throw new IllegalArgumentException("SKU不唯一。");}values.setSkuId(ids.getFirst()); }
            if (values.getSkuId()!=null && !filters.skuExists(values.getSkuId())) { throw new IllegalArgumentException("SKU不存在。"); }
        }
    }
    private void clear(AgentConditions conditions,String field) {
        switch(field) {
            case "metric": conditions.setMetric(null);break;
            case "time": conditions.setRangeStart(null);conditions.setRangeEnd(null);break;
            case "category": conditions.setCategoryId(null);break;
            case "sku": conditions.setSkuId(null);break;
            case "compare": conditions.setCompare(false);break;
            case "group": conditions.setGroupBy(null);break;
            case "filters": conditions.setFilters(new ArrayList<>());break;
            default: throw new IllegalArgumentException("未知条件。");
        }
    }
}
