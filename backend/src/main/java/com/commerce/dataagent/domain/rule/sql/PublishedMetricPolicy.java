package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import net.sf.jsqlparser.expression.*;
import net.sf.jsqlparser.expression.operators.arithmetic.Multiplication;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.relational.*;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.select.*;
import org.springframework.stereotype.Component;

/** 对已通过只读策略的发布指标查询，证明来源、粒度、过滤和聚合满足同版规则。 */
@Component
public class PublishedMetricPolicy {
    public void validate(SqlCandidate candidate,List<AnalyticsRule> rules) {
        if (inspect(candidate, rules) != null) {
            reject();
        }
    }

    /** 延后报告可纠正的偏差，继续证明过滤、来源、维度和其他指标。 */
    public SqlDefect inspect(SqlCandidate candidate, List<AnalyticsRule> rules) {
        SqlDefect defect = null;
        try {
            Select parsed=(Select)CCJSqlParserUtil.parse(candidate.getSql());
            if (!(parsed instanceof PlainSelect select) || select.getWithItemsList()!=null || select.getHaving()!=null) { reject(); }
            PlainSelect select=(PlainSelect)parsed;
            Map<String,String> aliases=new LinkedHashMap<>();Set<String> tables=new HashSet<>();
            source(select.getFromItem(),aliases,tables);
            if (select.getJoins()!=null) { for (Join join:select.getJoins()) { source(join.getRightItem(),aliases,tables); } }
            if (!tables.contains("q_order_events") || !Set.of("q_order_events","q_orders","q_order_items").containsAll(tables)) { reject(); }
            Map<String,Object> predicates=new LinkedHashMap<>();predicates(select.getWhere(),aliases,SqlParameters.bind(candidate.getParameters()),predicates);
            Map<String,Expression> outputs=new LinkedHashMap<>();
            for (SelectItem<?> item:select.getSelectItems()) {
                if (item.getAlias()==null) { reject(); }
                outputs.put(norm(item.getAlias().getName()),item.getExpression());
            }
            Set<String> expectedOutputs=new HashSet<>();String grouping=null;
            for (SqlMetricCheck check:candidate.getMetricChecks()) {
                AnalyticsRule rule=null;
                for (AnalyticsRule r:rules) { if (r.getMetricId().equals(check.getMetric())) { rule=r;break; } }
                if (rule==null || rule.getOperation()!=null || check.getStart()==null || check.getEnd()==null
                        || !check.getStart().isBefore(check.getEnd()) || Duration.between(check.getStart(),check.getEnd()).toDays()>366) { reject(); }
                String group=check.getGroupBy();
                if (group==null || !Set.of("TOTAL","CATEGORY","SKU","DAY").contains(group)
                        || (!group.equals("TOTAL") && !Arrays.asList(rule.getDimensions().split(",")).contains(group))) { reject(); }
                if (grouping!=null && !grouping.equals(group)) { reject(); } grouping=group;
                Map<String,Object> expected=new LinkedHashMap<>();expected.put("q_order_events.event_type=",rule.getEventType());
                String time="ORDER_CREATED_AT".equals(rule.getTimeField()) ? "q_orders.created_at" : "q_order_events.occurred_at";
                if (!Set.of("ORDER_CREATED_AT","EVENT_OCCURRED_AT").contains(rule.getTimeField())) { reject(); }
                expected.put(time+">=",check.getStart());expected.put(time+"<",check.getEnd());
                filter(expected,"q_order_items.sku_id=",check.getSkuId(),rule.getSkuFilter());
                filter(expected,"q_order_items.category_id=",check.getCategoryId(),rule.getCategoryFilter());
                if (!samePredicates(predicates, expected)) {
                    String alternate = time.equals("q_orders.created_at") ? "q_order_events.occurred_at" : "q_orders.created_at";
                    Map<String, Object> alternative = new LinkedHashMap<>(expected);
                    alternative.remove(time + ">=");
                    alternative.remove(time + "<");
                    alternative.put(alternate + ">=", check.getStart());
                    alternative.put(alternate + "<", check.getEnd());
                    if (!samePredicates(predicates, alternative)) {
                        reject();
                    }
                    defect = SqlDefect.METRIC_TIME_FIELD;
                }
                String column=norm(check.getColumn());Expression value=outputs.get(column);
                if (value==null || !expectedOutputs.add(column)) { reject(); }
                boolean needsItems = !group.equals("TOTAL") || check.getSkuId() != null || check.getCategoryId() != null
                        || rule.getSkuFilter() != null || rule.getCategoryFilter() != null;
                if (!aggregate(value, rule, aliases, tables.contains("q_order_items"), needsItems)) {
                    defect = SqlDefect.METRIC_AGGREGATION;
                }
                if (!group.equals("TOTAL")) {
                    expectedOutputs.add("dimension");Expression dimension=outputs.get("dimension");
                    if (dimension==null || select.getGroupBy()==null || select.getGroupBy().getGroupByExpressionList()==null
                            || select.getGroupBy().getGroupByExpressionList().size()!=1) { reject(); }
                    dimension(dimension,group,time,aliases,SqlParameters.bind(candidate.getParameters()));
                    Expression by=(Expression)select.getGroupBy().getGroupByExpressionList().getFirst();
                    if (!(by instanceof Column c && (c.getTable()==null || c.getTable().getName()==null) && norm(c.getColumnName()).equals("dimension"))) {
                        dimension(by,group,time,aliases,SqlParameters.bind(candidate.getParameters()));
                    }
                } else if (select.getGroupBy()!=null) { reject(); }
            }
            if (expectedOutputs.isEmpty() || !expectedOutputs.equals(outputs.keySet())) { reject(); }
            return defect;
        } catch (IllegalArgumentException rejected) { throw rejected; }
        catch (Exception unsupported) { throw new IllegalArgumentException("该指标SQL结构无法证明符合已发布口径。"); }
    }

    private void source(FromItem item,Map<String,String> aliases,Set<String> tables) {
        if (!(item instanceof Table)) { reject(); }
        Table table=(Table)item;String name=norm(table.getName());
        if (!tables.add(name)) { reject(); }
        aliases.put(table.getAlias()==null ? name : norm(table.getAlias().getName()),name);
    }
    private void predicates(Expression expression,Map<String,String> aliases,List<Object> parameters,Map<String,Object> values) {
        if (expression instanceof AndExpression and) { predicates(and.getLeftExpression(),aliases,parameters,values);predicates(and.getRightExpression(),aliases,parameters,values);return; }
        String op=expression instanceof EqualsTo ? "=" : expression instanceof GreaterThanEquals ? ">=" : expression instanceof MinorThan ? "<" : null;
        if (op==null || !(expression instanceof BinaryExpression)) { reject(); }
        BinaryExpression binary=(BinaryExpression)expression;
        if (!(binary.getLeftExpression() instanceof Column) || !(binary.getRightExpression() instanceof JdbcParameter)) { reject(); }
        String key=column((Column)binary.getLeftExpression(),aliases)+op;
        if (values.containsKey(key)) { reject(); }
        values.put(key,value(binary.getRightExpression(),parameters));
    }
    private void filter(Map<String,Object> expected,String key,Long requested,Long fixed) {
        if (requested!=null && fixed!=null && !requested.equals(fixed)) { reject(); }
        Long result=requested==null ? fixed : requested;
        if (result!=null) { if (result<=0) { reject(); } expected.put(key,result); }
    }
    private boolean samePredicates(Map<String,Object> actual,Map<String,Object> expected) {
        if (!actual.keySet().equals(expected.keySet())) { return false; }
        for (String key:expected.keySet()) {
            Object a=actual.get(key);Object e=expected.get(key);
            if (e instanceof Instant t) { if (!t.equals(instant(a))) { return false; } }
            else if (e instanceof Number n) { if (!(a instanceof Number) || new BigDecimal(a.toString()).compareTo(new BigDecimal(n.toString()))!=0) { return false; } }
            else if (!Objects.equals(a,e)) { return false; }
        }
        return true;
    }
    private Instant instant(Object value) {
        if (value instanceof Instant time) { return time; }
        if (!(value instanceof String)) { reject(); }
        String text=value.toString();
        try { return Instant.parse(text); }
        catch (java.time.format.DateTimeParseException local) { return LocalDateTime.parse(text.replace(' ','T')).toInstant(ZoneOffset.UTC); }
    }
    private boolean aggregate(Expression expression,AnalyticsRule rule,Map<String,String> aliases,boolean items,boolean needsItems) {
        if (expression instanceof Function coalesce && coalesce.getName().equalsIgnoreCase("COALESCE")) {
            if (coalesce.getParameters()==null || coalesce.getParameters().size()!=2 || !(coalesce.getParameters().get(1) instanceof LongValue zero) || zero.getValue()!=0) { reject(); }
            expression=(Expression)coalesce.getParameters().getFirst();
        }
        if (!(expression instanceof Function)) { reject(); }
        Function f=(Function)expression;
        String expected="COUNT_DISTINCT".equals(rule.getAggregation()) ? "COUNT" : rule.getAggregation();
        if (!Set.of("SUM", "COUNT", "AVG", "MIN", "MAX").contains(f.getName().toUpperCase(Locale.ROOT))
                || f.getParameters() == null || f.getParameters().size() != 1) {
            reject();
        }
        Expression arg=(Expression)f.getParameters().getFirst();String field=rule.getValueField();
        if (needsItems && !items) { reject(); }
        if (field.equals("LINE_AMOUNT")) {
            if (items) {
                if (!(arg instanceof Multiplication)) { reject(); }
                Multiplication m=(Multiplication)arg;
                Set<String> factors=new HashSet<>();factors.add(columnExpression(m.getLeftExpression(),aliases));factors.add(columnExpression(m.getRightExpression(),aliases));
                if (!factors.equals(Set.of("q_order_items.unit_price","q_order_items.quantity"))) { reject(); }
            } else if (!"SUM".equals(rule.getAggregation()) || !columnExpression(arg,aliases).equals("q_order_events.amount")) { reject(); }
        } else if (field.equals("QUANTITY")) {
            if (!items || !columnExpression(arg,aliases).equals("q_order_items.quantity")) { reject(); }
        } else if (field.equals("ORDER_ID")) {
            if (!Set.of("q_orders.id","q_order_events.order_id","q_order_items.order_id").contains(columnExpression(arg,aliases))) { reject(); }
            if (!items && !"COUNT_DISTINCT".equals(rule.getAggregation())) { reject(); }
        } else { reject(); }
        return f.getName().equalsIgnoreCase(expected) && f.isDistinct() == "COUNT_DISTINCT".equals(rule.getAggregation());
    }
    private void dimension(Expression expression,String group,String time,Map<String,String> aliases,List<Object> parameters) {
        if (group.equals("CATEGORY") || group.equals("SKU")) {
            if (expression instanceof CastExpression cast) {
                if (!Set.of("TEXT","BIGINT").contains(cast.getColDataType().toString().toUpperCase(Locale.ROOT))) { reject(); }
                expression=cast.getLeftExpression();
            }
            if (!columnExpression(expression,aliases).equals(group.equals("CATEGORY") ? "q_order_items.category_id" : "q_order_items.sku_id")) { reject(); }
            return;
        }
        if (expression instanceof Function format && format.getName().equalsIgnoreCase("TO_CHAR")) {
            if (format.getParameters()==null || format.getParameters().size()!=2
                    || !"YYYY-MM-DD".equals(value(format.getParameters().get(1),parameters))) { reject(); }
            expression=format.getParameters().getFirst();
        }
        if (expression instanceof CastExpression cast && cast.getColDataType().toString().equalsIgnoreCase("DATE")) {
            expression=cast.getLeftExpression();
        } else if (expression instanceof Function trunc && trunc.getName().equalsIgnoreCase("DATE_TRUNC")) {
            if (trunc.getParameters()==null || trunc.getParameters().size()!=2
                    || !"day".equals(value(trunc.getParameters().getFirst(),parameters))) { reject(); }
            expression=trunc.getParameters().get(1);
        } else { reject(); }
        if (!(expression instanceof TimezoneExpression)) { reject(); }
        TimezoneExpression zone=(TimezoneExpression)expression;
        if (zone.getTimezoneExpressions().size()!=1 || !"Asia/Shanghai".equals(value(zone.getTimezoneExpressions().getFirst(),parameters))
                || !columnExpression(zone.getLeftExpression(),aliases).equals(time)) { reject(); }
    }
    private String columnExpression(Expression e,Map<String,String> aliases) { if (!(e instanceof Column)) { reject(); } return column((Column)e,aliases); }
    private String column(Column c,Map<String,String> aliases) {
        String name=norm(c.getColumnName());String qualifier=c.getTable()==null ? null : c.getTable().getName();
        if (qualifier==null && aliases.size()==1) { return aliases.values().iterator().next()+"."+name; }
        String table=aliases.get(norm(qualifier));if (table==null) { reject(); }return table+"."+name;
    }
    private Object value(Expression e,List<Object> parameters) {
        if (!(e instanceof JdbcParameter p) || p.getIndex()==null || p.getIndex()<1 || p.getIndex()>parameters.size()) { reject(); }
        return parameters.get(((JdbcParameter)e).getIndex()-1);
    }
    private String norm(String value) { return SqlIdentifiers.identifier(value); }
    private void reject() { throw new IllegalArgumentException("该指标SQL结构不符合已发布口径。"); }
}
