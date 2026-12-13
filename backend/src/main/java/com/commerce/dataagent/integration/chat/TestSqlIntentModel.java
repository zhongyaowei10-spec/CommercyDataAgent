package com.commerce.dataagent.integration.chat;
import com.commerce.dataagent.domain.dto.agent.AgentConditions;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
/** 隔离profile中的SQL模型替身，SQL仍经过真实AST/口径/只读连接校验。 */
@Component
@Profile("agent-model-test")
public class TestSqlIntentModel implements SqlIntentModel {
    @Override public SqlAgentResult generate(SqlModelInput input){
        SqlAgentResult result=new SqlAgentResult();result.setProtocolVersion(2);
        AnalyticsRule selected=null;
        for(AnalyticsRule rule:input.rules()){if(Objects.equals(rule.getMetricId(),input.task().getConditions().getMetric())){selected=rule;}}
        if(selected==null){result.setStatus(SqlGenerationStatus.CLARIFY);result.setMissingFields(List.of("metric"));return result;}
        result.setStatus(SqlGenerationStatus.READY);
        AgentConditions conditions=input.task().getConditions();
        SqlCandidate candidate=candidate(selected,conditions,conditions.getRangeStart(),conditions.getRangeEnd());
        if(conditions.getCompare()){candidate.setComparison(candidate(selected,conditions,conditions.getRangeStart().minusSeconds(7*86400),conditions.getRangeEnd().minusSeconds(7*86400)));}
        result.setCandidate(candidate);return result;
    }
    private SqlCandidate candidate(AnalyticsRule rule,AgentConditions conditions,Instant start,Instant end){
        SqlCandidate candidate=new SqlCandidate();candidate.setRoute("QUERY");candidate.setCalculation("按同版成功事件和成交快照统计。");
        boolean grouped=conditions.getGroupBy()!=null;
        boolean items=conditions.getSkuId()!=null || conditions.getCategoryId()!=null || grouped || "QUANTITY".equals(rule.getValueField()) || rule.getSkuFilter()!=null || rule.getCategoryFilter()!=null;
        String time="ORDER_CREATED_AT".equals(rule.getTimeField()) ? "o.created_at" : "e.occurred_at";
        String field=switch(rule.getValueField()){case "ORDER_ID" -> "e.order_id";case "QUANTITY" -> "i.quantity";default -> items ? "i.unit_price*i.quantity" : "e.amount";};
        String aggregate="COUNT_DISTINCT".equals(rule.getAggregation()) ? "COUNT(DISTINCT "+field+")" : "COALESCE("+rule.getAggregation()+"("+field+"),0)";
        List<SqlParameter> parameters=new ArrayList<>();String dimension="";
        if(grouped){dimension=switch(conditions.getGroupBy()) {case "CATEGORY" -> "i.category_id";case "SKU" -> "i.sku_id";default -> "DATE(CONVERT_TZ("+time+",?,?))";};
            if("DAY".equals(conditions.getGroupBy())){parameters.add(parameter(SqlParameterType.STRING,"+00:00"));parameters.add(parameter(SqlParameterType.STRING,"+08:00"));}}
        String from="q_order_events e";
        if(items || time.startsWith("o.")){from+=" JOIN q_orders o ON o.id=e.order_id";}
        if(items){from+=" JOIN q_order_items i ON i.order_id=o.id";}
        String sql="SELECT "+(grouped ? dimension+" AS dimension," : "")+aggregate+" AS value FROM "+from+" WHERE e.event_type=? AND "+time+">=? AND "+time+"<?";
        parameters.add(parameter(SqlParameterType.STRING,rule.getEventType()));parameters.add(parameter(SqlParameterType.INSTANT,start.toString()));parameters.add(parameter(SqlParameterType.INSTANT,end.toString()));
        Long sku=conditions.getSkuId()==null ? rule.getSkuFilter() : conditions.getSkuId();Long category=conditions.getCategoryId()==null ? rule.getCategoryFilter() : conditions.getCategoryId();
        if(sku!=null){sql+=" AND i.sku_id=?";parameters.add(parameter(SqlParameterType.LONG,sku.toString()));}
        if(category!=null){sql+=" AND i.category_id=?";parameters.add(parameter(SqlParameterType.LONG,category.toString()));}
        if(grouped){sql+=" GROUP BY dimension";}
        candidate.setSql(sql);candidate.setParameters(parameters);
        SqlMetricCheck check=new SqlMetricCheck();check.setColumn("value");check.setMetric(rule.getMetricId());check.setStart(start);check.setEnd(end);check.setSkuId(conditions.getSkuId());check.setCategoryId(conditions.getCategoryId());check.setGroupBy(grouped ? conditions.getGroupBy() : "TOTAL");candidate.setMetricChecks(List.of(check));return candidate;
    }
    private SqlParameter parameter(SqlParameterType type,String value){SqlParameter p=new SqlParameter();p.setType(type);p.setValue(value);return p;}
}
