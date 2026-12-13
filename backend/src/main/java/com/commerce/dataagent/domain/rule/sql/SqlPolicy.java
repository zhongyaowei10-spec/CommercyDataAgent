package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import java.util.*;
import net.sf.jsqlparser.expression.*;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.relational.*;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.*;
import org.springframework.stereotype.Component;

/** 只允许可完整遍历的查询子集；未知语法树节点一律拒绝。 */
@Component
public class SqlPolicy {
    private static final Set<String> BINARY=Set.of("Addition","Subtraction","Multiplication","Division","IntegerDivision","Modulo",
        "AndExpression","OrExpression","EqualsTo","NotEqualsTo","GreaterThan","GreaterThanEquals","MinorThan","MinorThanEquals","LikeExpression");
    private static final Set<String> FUNCTIONS=Set.of("SUM","COUNT","AVG","MIN","MAX","COALESCE","NULLIF","IFNULL","IF","ABS","ROUND",
        "FLOOR","CEIL","LOWER","UPPER","LENGTH","CHAR_LENGTH","CONCAT","DATE","DATE_FORMAT","DATEDIFF","TIMESTAMPDIFF","TIMESTAMPADD",
        "CONVERT_TZ","YEAR","MONTH","DAY","HOUR","WEEKDAY");
    private static final Set<String> WINDOWS=Set.of("ROW_NUMBER","RANK","DENSE_RANK","LAG","LEAD","FIRST_VALUE","LAST_VALUE","SUM","COUNT","AVG","MIN","MAX");

    public ValidatedSql validate(String sql,SqlCatalogSnapshot catalog,List<Object> parameters) {
        Inspection inspection = inspect(sql, catalog, parameters);
        if (inspection.defect() != null) {
            throw fail("SQL未通过结构或参数检查。");
        }
        return inspection.validated();
    }

    /** 有局部错误时只给出列名和错误类型，不产生可执行 SQL。 */
    public record Inspection(Set<String> outputs, ValidatedSql validated, SqlDefect defect) { }

    public Inspection inspect(String sql, SqlCatalogSnapshot catalog, List<Object> parameters) {
        if (sql==null || sql.isBlank() || sql.length()>24000 || parameters==null || parameters.size()>200
                || sql.contains("/*") || sql.contains("--") || sql.contains("#") || sql.contains("@")) { throw fail("SQL长度、注释或变量不符合只读策略。"); }
        try {
            net.sf.jsqlparser.statement.Statements statements=CCJSqlParserUtil.parseStatements(sql,parser->parser.withTimeOut(1000));
            if (statements.size()!=1) { throw fail("仅支持单条只读SELECT。"); }
            Statement statement=statements.get(0);
            if (!(statement instanceof Select select)) { throw fail("仅支持单条只读SELECT。"); }
            Check check=new Check(catalog,parameters);
            Source output=check.select(select,null,new LinkedHashMap<>(),0);
            if (check.parameters != parameters.size()) {
                check.defect = SqlDefect.BIND_COUNT;
            }
            Set<String> names = output.columns().keySet();
            if (check.defect != null) {
                return new Inspection(names, null, check.defect);
            }
            return new Inspection(names, new ValidatedSql(select.toString(), parameters, catalog.schema(), names), null);
        } catch (IllegalArgumentException invalid) { throw invalid; }
        catch (Exception invalid) { throw fail("SQL语法无效或不受支持。"); }
    }

    private static IllegalArgumentException fail(String reason) { return new IllegalArgumentException(reason); }
    private static String identifier(String name) {
        if (name==null) { throw fail("缺少标识符。"); }
        String result=name.replace("`","").toLowerCase(Locale.ROOT);
        if (!result.matches("[a-z_][a-z0-9_]{0,63}")) { throw fail("SQL标识符无效。"); }
        return result;
    }

    private record Origin(String table,String column) { }
    private record Source(Map<String,Origin> columns) { }
    private static final class Scope {
        final Map<String,Source> sources=new LinkedHashMap<>();
        final Scope parent;
        Set<String> outputs=Set.of();
        Scope(Scope parent) { this.parent=parent; }
    }

    private static final class Check {
        final SqlCatalogSnapshot catalog;
        final List<Object> values;
        SqlDefect defect;
        int parameters;
        int nodes;
        Check(SqlCatalogSnapshot catalog,List<Object> values) { this.catalog=catalog; this.values=values; }

        Source select(Select select,Scope parent,Map<String,Source> inherited,int depth) {
            if (depth>12 || ++nodes>3000) { throw fail("SQL嵌套过深。"); }
            noOptions(select,"getForClause","getForMode","getForUpdateTable","getWait","isNoWait","isSkipLocked","getIsolation","getFetch","getLimitBy","getPivot","getUnPivot");
            Map<String,Source> ctes=new LinkedHashMap<>(inherited);
            if (select.getWithItemsList()!=null) {
                for (WithItem<?> with:select.getWithItemsList()) {
                    if (with.isRecursive() || with.getSelect()==null || with.getWithItemList()!=null) { throw fail("不支持递归、写入或列重命名CTE。"); }
                    String name=identifier(with.getAliasName());
                    if (catalog.tables().containsKey(name) || ctes.containsKey(name)) { throw fail("CTE名称重复或覆盖授权表。"); }
                    ctes.put(name,select(with.getSelect(),parent,ctes,depth+1));
                }
            }
            Source result;
            Scope scope=new Scope(parent);
            if (select instanceof ParenthesedSelect nested) {
                noOptions(nested,"getSampleClause");
                result=select(nested.getSelect(),parent,ctes,depth+1);
                scope.sources.put("derived",result);
            } else if (select instanceof SetOperationList union) {
                if (union.getSelects().size()>8) { throw fail("联合查询分支过多。"); }
                for (SetOperation op:union.getOperations()) {
                    if (!(op instanceof UnionOp u) || !u.isAll()) { throw fail("仅支持UNION ALL。"); }
                }
                result=null;
                for (Select branch:union.getSelects()) {
                    Source next=select(branch,parent,ctes,depth+1);
                    if (result!=null && result.columns().size()!=next.columns().size()) { throw fail("联合查询列数不同。"); }
                    if (result==null) { result=next; }
                }
                if (result==null) { throw fail("联合查询为空。"); }
                scope.sources.put("union",result);
            } else if (select instanceof PlainSelect plain) {
                noOptions(plain,"getIntoTables","getIntoTempTable","getLateralViews","getTop","getSkip","getFirst","getOptimizeFor",
                    "getOracleHint","getOracleHierarchical","getPreferringClause","getForXmlPath","getKsqlWindow","isEmitChanges",
                    "getWindowDefinitions","getMySqlSqlCalcFoundRows","getMySqlSqlCacheFlag","getMySqlHintStraightJoin","getQualify",
                    "getBigQuerySelectQualifier","getSampleClause","isUsingFinal","isUsingOnly","isUseWithNoLog");
                if (plain.getFromItem()==null || plain.getSelectItems()==null || plain.getSelectItems().size()>150) { throw fail("请从获准业务表选择明确的结果列。"); }
                from(plain.getFromItem(),scope,ctes,depth);
                if (plain.getJoins()!=null) {
                    for (Join join:plain.getJoins()) {
                        if (join.isSimple() || join.isCross() || join.isNatural() || join.isRight() || join.isFull() || join.isApply()
                                || join.isSemi() || join.isStraight() || join.isGlobal() || join.isWindowJoin() || join.getJoinHint()!=null
                                || (join.getUsingColumns()!=null && !join.getUsingColumns().isEmpty()) || join.getOnExpressions().isEmpty()) { throw fail("关联类型不受支持或缺少ON条件。"); }
                        Set<String> previous=new LinkedHashSet<>(scope.sources.keySet());
                        String right=from(join.getRightItem(),scope,ctes,depth);
                        List<Expression> conditions=new ArrayList<>(join.getOnExpressions());
                        for (Expression condition:conditions) { expression(condition,scope,ctes,depth,false); }
                        if (!provesJoin(conditions,scope,right,previous)) { throw fail("关联没有完整匹配获准业务键。"); }
                    }
                }
                Map<String,Origin> outputs=new LinkedHashMap<>(); int anonymous=0;
                for (SelectItem<?> item:plain.getSelectItems()) {
                    Expression e=item.getExpression(); expression(e,scope,ctes,depth,false);
                    String name=item.getAlias()!=null ? identifier(item.getAlias().getName())
                        : e instanceof Column column ? identifier(column.getColumnName()) : "expression_"+(++anonymous);
                    if (outputs.containsKey(name)) { throw fail("结果列名称重复，请设置不同别名。"); }
                    outputs.put(name,e instanceof Column column ? resolve(column,scope,false) : null);
                }
                scope.outputs=outputs.keySet();
                expression(plain.getWhere(),scope,ctes,depth,false);
                if (plain.getGroupBy()!=null) {
                    noOptions(plain.getGroupBy(),"getGroupingSets");
                    if (plain.getGroupBy().getGroupByExpressionList()!=null) {
                        for (Object e:plain.getGroupBy().getGroupByExpressionList()) { expression((Expression)e,scope,ctes,depth,true); }
                    }
                }
                if (plain.getDistinct()!=null) { noOptions(plain.getDistinct(),"getOnSelectItems"); }
                expression(plain.getHaving(),scope,ctes,depth,true);
                result=new Source(Collections.unmodifiableMap(outputs));
            } else { throw fail("不支持该SELECT语法结构。"); }
            scope.outputs=result.columns().keySet();
            order(select.getOrderByElements(),scope,ctes,depth);
            if (select.getLimit()!=null) {
                noOptions(select.getLimit(),"getByExpressions");
                limit(select.getLimit().getRowCount()); limit(select.getLimit().getOffset());
            }
            if (select.getOffset()!=null) { limit(select.getOffset().getOffset()); }
            return result;
        }

        String from(FromItem item,Scope scope,Map<String,Source> ctes,int depth) {
            noOptions(item,"getPivot","getUnPivot","getSampleClause");
            Source source; String name;
            if (item instanceof Table table) {
                noOptions(table,"getIndexHint","getSqlServerHints");
                if (table.getNameParts().size()>2) { throw fail("不能访问跨服务器对象。"); }
                String schema=table.getSchemaName();
                if (schema!=null && !identifier(schema).equals(catalog.schema())) { throw fail("不能访问授权库之外的表。"); }
                name=identifier(table.getName());
                source=ctes.get(name);
                if (source==null) {
                    Set<String> columns=catalog.tables().get(name);
                    if (columns==null) { throw fail("查询引用未授权表。"); }
                    Map<String,Origin> origins=new LinkedHashMap<>();
                    for (String column:columns) { origins.put(column,new Origin(name,column)); }
                    source=new Source(origins);
                }
            } else if (item instanceof ParenthesedSelect nested) {
                if (item.getAlias()==null) { throw fail("派生表需要别名。"); }
                source=select(nested,scope.parent,ctes,depth+1); name=identifier(item.getAlias().getName());
            } else { throw fail("不支持函数表、横向表或其他数据来源。"); }
            if (item.getAlias()!=null) { name=identifier(item.getAlias().getName()); }
            if (scope.sources.putIfAbsent(name,source)!=null) { throw fail("表别名重复。"); }
            return name;
        }

        Origin resolve(Column column,Scope scope,boolean outputAllowed) {
            String name=identifier(column.getColumnName());
            Table qualifier=column.getTable();
            if (qualifier!=null && qualifier.getSchemaName()!=null) { throw fail("列请使用表别名限定。"); }
            String alias=qualifier==null ? null : qualifier.getName();
            if (alias!=null && !alias.isBlank()) {
                String key=identifier(alias);
                for (Scope current=scope;current!=null;current=current.parent) {
                    Source source=current.sources.get(key);
                    if (source!=null) {
                        if (!source.columns().containsKey(name)) { throw fail("引用未知或未授权列。"); }
                        return source.columns().get(name);
                    }
                }
                // 只接受单一来源且能反查到同一授权列的原表名，不能猜测未知别名。
                if (scope.parent == null && scope.sources.size() == 1) {
                    Origin origin = scope.sources.values().iterator().next().columns().get(name);
                    if (origin != null && origin.table().equals(key)) {
                        defect = SqlDefect.ALIAS_REFERENCE;
                        return origin;
                    }
                }
                throw fail("引用未知表别名。");
            }
            if (outputAllowed && scope.outputs.contains(name)) { return null; }
            for (Scope current=scope;current!=null;current=current.parent) {
                int count=0; Origin origin=null;
                for (Source source:current.sources.values()) {
                    if (source.columns().containsKey(name)) { count++; origin=source.columns().get(name); }
                }
                if (count>1) { throw fail("列存在歧义，请使用别名。"); }
                if (count==1) { return origin; }
            }
            throw fail("引用未知或未授权列。");
        }

        private void checkBinding(Origin origin, JdbcParameter parameter) {
            Integer position = parameter.getIndex();
            if (origin == null || position == null || position < 1 || position > values.size()) {
                return;
            }
            String type = catalog.types().getOrDefault(origin.table(), Map.of()).get(origin.column());
            Object value = values.get(position - 1);
            if (type != null && Set.of("bigint", "int", "integer", "smallint").contains(type.toLowerCase(Locale.ROOT))
                    && value instanceof String text) {
                long parsed = Long.parseLong(text);
                if (!Long.toString(parsed).equals(text)) {
                    throw fail("整数参数无法无损转换。");
                }
                defect = SqlDefect.BIND_TYPE;
            }
        }

        void expression(Expression e,Scope scope,Map<String,Source> ctes,int depth,boolean outputAllowed) {
            if (e==null) { return; }
            if (depth>12 || ++nodes>3000) { throw fail("表达式复杂度超出限制。"); }
            if (e instanceof Column c) { resolve(c,scope,outputAllowed); return; }
            if (e instanceof JdbcParameter p) {
                if (p.isUseFixedIndex()) {
                    throw fail("不支持编号占位符。");
                }
                if (p.getIndex() != null && p.getIndex() > values.size()) {
                    defect = SqlDefect.BIND_COUNT;
                }
                parameters++; return;
            }
            if (e instanceof LongValue || e instanceof DoubleValue || e instanceof NullValue) { return; }
            if (e instanceof StringValue) { throw fail("字符串值须使用绑定参数。"); }
            if (e instanceof Select nested) { select(nested,scope,ctes,depth+1); return; }
            if (e instanceof BinaryExpression binary && BINARY.contains(e.getClass().getSimpleName())) {
                expression(binary.getLeftExpression(),scope,ctes,depth+1,outputAllowed);
                expression(binary.getRightExpression(),scope,ctes,depth+1,outputAllowed);
                if (binary instanceof EqualsTo && binary.getLeftExpression() instanceof Column column
                        && binary.getRightExpression() instanceof JdbcParameter parameter) {
                    checkBinding(resolve(column, scope, outputAllowed), parameter);
                }
                return;
            }
            if (e instanceof Function f) {
                String name=f.getName().toUpperCase(Locale.ROOT);
                if (!FUNCTIONS.contains(name)) { throw fail("函数不在只读白名单内。"); }
                noOptions(f,"getAttribute","getKeep","getHavingClause","getNamedParameters","getOrderByElements","getLimit");
                int arity = f.getParameters() == null ? 0 : f.getParameters().size();
                if (("ROUND".equals(name) && (arity < 1 || arity > 2))
                        || ("ABS".equals(name) && arity != 1)) {
                    defect = SqlDefect.SQL_SYNTAX;
                }
                if (f.getParameters()!=null) {
                    int index=0;
                    for (Object raw:f.getParameters()) {
                        Expression argument=(Expression)raw;
                        if (argument instanceof AllColumns && name.equals("COUNT")) { index++; continue; }
                        if (index==0 && Set.of("TIMESTAMPDIFF","TIMESTAMPADD").contains(name) && argument instanceof Column unit
                                && Set.of("SECOND","MINUTE","HOUR","DAY","WEEK","MONTH","YEAR").contains(unit.getColumnName().toUpperCase(Locale.ROOT))) { index++; continue; }
                        expression(argument,scope,ctes,depth+1,false); index++;
                    }
                }
                return;
            }
            if (e instanceof AnalyticExpression analytic) {
                if (!WINDOWS.contains(analytic.getName().toUpperCase(Locale.ROOT))) { throw fail("窗口函数不受支持。"); }
                noOptions(analytic,"getWindowElement","getWindowName","getKeep","getHavingClause","getFilterExpression","getFuncOrderBy","getLimit");
                expression(analytic.getExpression(),scope,ctes,depth+1,false);
                expression(analytic.getOffset(),scope,ctes,depth+1,false);
                expression(analytic.getDefaultValue(),scope,ctes,depth+1,false);
                if (analytic.getPartitionExpressionList()!=null) {
                    for (Object part:analytic.getPartitionExpressionList()) { expression((Expression)part,scope,ctes,depth+1,false); }
                }
                order(analytic.getOrderByElements(),scope,ctes,depth); return;
            }
            if (e instanceof ExpressionList<?> list) {
                for (Object item:list) { expression((Expression)item,scope,ctes,depth+1,outputAllowed); } return;
            }
            if (e instanceof Between b) {
                expression(b.getLeftExpression(),scope,ctes,depth+1,false); expression(b.getBetweenExpressionStart(),scope,ctes,depth+1,false);
                expression(b.getBetweenExpressionEnd(),scope,ctes,depth+1,false); return;
            }
            if (e instanceof InExpression in) {
                expression(in.getLeftExpression(),scope,ctes,depth+1,false); expression(in.getRightExpression(),scope,ctes,depth+1,false); return;
            }
            if (e instanceof ExistsExpression exists) { expression(exists.getRightExpression(),scope,ctes,depth+1,false); return; }
            if (e instanceof IsNullExpression n) { expression(n.getLeftExpression(),scope,ctes,depth+1,false); return; }
            if (e instanceof NotExpression n) { expression(n.getExpression(),scope,ctes,depth+1,false); return; }
            if (e instanceof SignedExpression n) { expression(n.getExpression(),scope,ctes,depth+1,false); return; }
            if (e instanceof CaseExpression c) {
                expression(c.getSwitchExpression(),scope,ctes,depth+1,false);
                for (WhenClause w:c.getWhenClauses()) { expression(w.getWhenExpression(),scope,ctes,depth+1,false); expression(w.getThenExpression(),scope,ctes,depth+1,false); }
                expression(c.getElseExpression(),scope,ctes,depth+1,false); return;
            }
            if (e instanceof CastExpression cast) {
                if (!cast.getColDataType().toString().toUpperCase(Locale.ROOT).matches("(DECIMAL|SIGNED|UNSIGNED|CHAR|DATE|DATETIME)(\\s*\\([0-9, ]+\\))?")) { throw fail("转换类型不受支持。"); }
                expression(cast.getLeftExpression(),scope,ctes,depth+1,false); return;
            }
            throw fail("不支持表达式："+e.getClass().getSimpleName());
        }

        void order(List<OrderByElement> order,Scope scope,Map<String,Source> ctes,int depth) {
            if (order!=null) { for (OrderByElement item:order) { expression(item.getExpression(),scope,ctes,depth+1,true); } }
        }
        void limit(Expression expression) {
            if (expression==null) { return; }
            long value;
            if (expression instanceof LongValue v) { value=v.getValue(); }
            else if (expression instanceof JdbcParameter p && p.getIndex()!=null && p.getIndex()<=values.size()
                    && values.get(p.getIndex()-1) instanceof Number n) { parameters++; value=n.longValue(); }
            else { throw fail("分页参数须为有界整数。"); }
            if (value<0 || value>100000) { throw fail("分页参数超出范围。"); }
        }

        boolean provesJoin(List<Expression> conditions,Scope scope,String right,Set<String> previous) {
            List<Set<Origin>> pairs=new ArrayList<>();
            for (Expression condition:conditions) { joinPairs(condition,scope,pairs,right,previous); }
            Set<Origin> rightOrigins=new HashSet<>(scope.sources.get(right).columns().values());
            for (SqlRelation relation:catalog.relations()) {
                boolean complete=true;
                for (int i=0;i<relation.sourceColumns().size();i++) {
                    Origin a=new Origin(relation.sourceTable(),relation.sourceColumns().get(i));
                    Origin b=new Origin(relation.targetTable(),relation.targetColumns().get(i));
                    if (a.equals(b) || !pairs.contains(Set.of(a,b)) || !(rightOrigins.contains(a) || rightOrigins.contains(b))) { complete=false; break; }
                }
                if (complete) { return true; }
            }
            return false;
        }
        void joinPairs(Expression e,Scope scope,List<Set<Origin>> pairs,String joined,Set<String> previous) {
            if (e instanceof AndExpression and) { joinPairs(and.getLeftExpression(),scope,pairs,joined,previous); joinPairs(and.getRightExpression(),scope,pairs,joined,previous); return; }
            if (e instanceof EqualsTo eq && eq.getLeftExpression() instanceof Column a && eq.getRightExpression() instanceof Column b) {
                Origin left=resolve(a,scope,false); Origin right=resolve(b,scope,false);
                String aAlias=columnAlias(a,scope); String bAlias=columnAlias(b,scope);
                boolean connectsNew=(joined.equals(aAlias) && previous.contains(bAlias)) || (joined.equals(bAlias) && previous.contains(aAlias));
                if (connectsNew && left!=null && right!=null && !left.equals(right)) { pairs.add(Set.of(left,right)); }
                return;
            }
            throw fail("ON仅支持明确的关联键等值条件。");
        }
        String columnAlias(Column column,Scope scope) {
            if (column.getTable()!=null && column.getTable().getName()!=null) { return identifier(column.getTable().getName()); }
            String name=identifier(column.getColumnName()); String alias=null;
            for (Map.Entry<String,Source> entry:scope.sources.entrySet()) {
                if (entry.getValue().columns().containsKey(name)) {
                    if (alias!=null) { throw fail("关联列存在歧义。"); }
                    alias=entry.getKey();
                }
            }
            return alias;
        }
        void noOptions(Object object,String... getters) {
            for (String getter:getters) {
                try {
                    Object value=object.getClass().getMethod(getter).invoke(object);
                    if (value!=null && !Boolean.FALSE.equals(value) && (!(value instanceof Collection<?> c) || !c.isEmpty())
                            && (!(value instanceof String text) || !text.isEmpty())) { throw fail("查询包含不受支持的选项："+getter); }
                } catch (NoSuchMethodException notOnNode) { /* 同策略用于不同节点，缺少可选属性表示该节点不具备此选项。 */ }
                catch (ReflectiveOperationException invalid) { throw fail("无法校验查询选项。"); }
            }
        }
    }
}
