package com.commerce.dataagent.domain.rule.sql;
import com.commerce.dataagent.domain.dto.sql.*;
import java.util.*;
import net.sf.jsqlparser.expression.*;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.relational.*;
import net.sf.jsqlparser.schema.*;
import net.sf.jsqlparser.statement.select.*;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
/** 结构化额外筛选必须是授权字段和明确类型，候选必须证明包含所有强制谓词。 */
public final class SqlFilterPolicy {
    private SqlFilterPolicy() { }
    public static void validateFields(SqlAgentTask task) {
        if(task.getFilters().size()>20){throw new IllegalArgumentException("筛选过多。");}
        for(SqlTaskFilter filter:task.getFilters()) {
            if(filter==null || filter.getField()==null || filter.getOperator()==null || filter.getType()==null || filter.getValues()==null
                || filter.getValues().isEmpty() || filter.getValues().size()>50 || (filter.getOperator()!=SqlFilterOperator.IN && filter.getValues().size()!=1)) {
                throw new IllegalArgumentException("筛选协议无效。");
            }
            String[] parts=filter.getField().split("\\.");
            if(parts.length!=2 || !task.getCatalog().tables().getOrDefault(parts[0],Set.of()).contains(parts[1])){throw new IllegalArgumentException("筛选字段未授权。");}
            String type=task.getCatalog().types().get(parts[0]).get(parts[1]).toLowerCase(Locale.ROOT);
            boolean valid=switch(filter.getType()) {
                case LONG -> type.contains("int");
                case DECIMAL -> type.contains("decimal") || type.contains("numeric");
                case INSTANT -> type.contains("datetime") || type.contains("timestamp");
                case BOOLEAN -> type.equals("tinyint(1)") || type.equals("boolean");
                case STRING -> type.contains("char") || type.contains("text") || type.startsWith("enum");
                case NULL -> false;
            };
            if(!valid){throw new IllegalArgumentException("筛选类型与目录不符。");}
            for(SqlParameter parameter:filter.getValues()){if(parameter==null || parameter.getType()!=filter.getType()){throw new IllegalArgumentException("筛选参数类型不符。");}}
            SqlParameters.bind(filter.getValues());
        }
    }
    public static void prove(SqlAgentTask task,SqlCandidate candidate) {
        validateFields(task);if(task.getFilters().isEmpty()){return;}
        try {
            Select parsed=(Select)CCJSqlParserUtil.parse(candidate.getSql());
            if(!(parsed instanceof PlainSelect select) || parsed.getWithItemsList()!=null){throw new IllegalArgumentException("筛选无法证明。");}
            Map<String,String> aliases=new HashMap<>();
            table(select.getFromItem(),aliases);
            if(select.getJoins()!=null){for(Join join:select.getJoins()){table(join.getRightItem(),aliases);}}
            Map<String,List<Object>> predicates=new HashMap<>();
            collect(select.getWhere(),aliases,SqlParameters.bind(candidate.getParameters()),predicates);
            for(SqlTaskFilter filter:task.getFilters()) {
                String key=filter.getField()+":"+filter.getOperator();
                if(!Objects.equals(predicates.get(key),SqlParameters.bind(filter.getValues()))){throw new IllegalArgumentException("候选遗漏或更改筛选。");}
            }
        } catch(IllegalArgumentException invalid){throw invalid;}
        catch(Exception invalid){throw new IllegalArgumentException("筛选无法证明。");}
    }
    private static void table(FromItem item,Map<String,String> aliases) {
        if(!(item instanceof Table table)){throw new IllegalArgumentException("筛选来源不受支持。");}
        aliases.put(SqlIdentifiers.identifier(table.getAlias()==null ? table.getName() : table.getAlias().getName()),SqlIdentifiers.identifier(table.getName()));
    }
    private static String field(Expression expression,Map<String,String> aliases) {
        if(!(expression instanceof Column column)){throw new IllegalArgumentException("筛选列无效。");}
        String table=column.getTable()==null ? null : column.getTable().getName();
        if(table!=null){table=SqlIdentifiers.identifier(table);}
        if(table==null && aliases.size()==1){table=aliases.keySet().iterator().next();}
        if(!aliases.containsKey(table)){throw new IllegalArgumentException("筛选列歧义。");}
        return aliases.get(table)+"."+SqlIdentifiers.identifier(column.getColumnName());
    }
    private static Object value(Expression expression,List<Object> parameters) {
        if(!(expression instanceof JdbcParameter parameter) || parameter.getIndex()==null){throw new IllegalArgumentException("筛选值必须绑定。");}
        return parameters.get(parameter.getIndex()-1);
    }
    private static void collect(Expression expression,Map<String,String> aliases,List<Object> parameters,Map<String,List<Object>> found) {
        if(expression instanceof AndExpression and){collect(and.getLeftExpression(),aliases,parameters,found);collect(and.getRightExpression(),aliases,parameters,found);return;}
        String op=expression instanceof EqualsTo ? "EQ" : expression instanceof GreaterThanEquals ? "GE" : expression instanceof MinorThan ? "LT" : null;
        if(op!=null && expression instanceof BinaryExpression binary) {
            String key=field(binary.getLeftExpression(),aliases)+":"+op;
            if(found.put(key,Collections.singletonList(value(binary.getRightExpression(),parameters)))!=null){throw new IllegalArgumentException("重复筛选。");}return;
        }
        if(expression instanceof InExpression in && !in.isNot() && in.getRightExpression() instanceof ExpressionList<?> values) {
            List<Object> bindings=new ArrayList<>();for(Object item:values){bindings.add(value((Expression)item,parameters));}
            if(found.put(field(in.getLeftExpression(),aliases)+":IN",bindings)!=null){throw new IllegalArgumentException("重复筛选。");}return;
        }
        throw new IllegalArgumentException("筛选组合无法证明。");
    }
}
