package com.commerce.dataagent.mapper.query;

import com.commerce.dataagent.domain.dto.sql.ValidatedSql;
import java.util.Map;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.select.Select;

/** 仅转换占位符，不拼接业务值，不接受用户提供的 MyBatis 模板。 */
public final class ReadOnlyQuerySql {
    private ReadOnlyQuerySql() { }
    public static String select(Map<String,Object> args) {
        ValidatedSql query=(ValidatedSql)args.get("query");
        String sql=query.sql();
        if (sql==null || sql.isBlank() || sql.length()>24000 || sql.contains("${") || sql.contains("#{")
                || sql.contains("--") || sql.contains("/*") || sql.contains(";") || sql.contains("`") || sql.contains("$")) {
            throw new IllegalArgumentException("查询载荷不是受控单条SQL。");
        }
        try {
            if (!(CCJSqlParserUtil.parse(sql,p->p.withTimeOut(1000)) instanceof Select)) {
                throw new IllegalArgumentException("只能执行只读SELECT。");
            }
        } catch (Exception invalid) { throw new IllegalArgumentException("查询载荷无效。"); }
        StringBuilder bound=new StringBuilder();
        char quote=0; int parameter=0;
        for (int i=0;i<sql.length();i++) {
            char current=sql.charAt(i);
            if (quote!=0) {
                bound.append(current);
                if (current==quote) {
                    if (i+1<sql.length() && sql.charAt(i+1)==quote) { bound.append(quote); i++; }
                    else { quote=0; }
                }
            } else if (current=='\'' || current=='"') { quote=current; bound.append(current); }
            else if (current=='?') { bound.append("#{query.parameters[").append(parameter++).append("],jdbcType=OTHER}"); }
            else { bound.append(current); }
        }
        if (quote!=0 || parameter!=query.parameters().size()) { throw new IllegalArgumentException("绑定参数数量不匹配。"); }
        return "SELECT * FROM ("+bound+") AS bounded_query LIMIT 1001";
    }
}
