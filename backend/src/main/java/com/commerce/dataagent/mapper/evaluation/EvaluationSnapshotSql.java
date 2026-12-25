package com.commerce.dataagent.mapper.evaluation;
import java.util.List;
import java.util.Map;

/** 标识符只来自已授权目录且再做字符校验，永不接受样本里的表列配置。 */
public final class EvaluationSnapshotSql {
    public static String select(Map<String,Object> args) {
        String table = String.valueOf(args.get("table"));
        if (!table.matches("q_[a-z0-9_]{1,60}")) { throw new IllegalArgumentException("基线表无效。"); }
        @SuppressWarnings("unchecked")
        List<String> columns = (List<String>) args.get("columns");
        if (columns == null || columns.isEmpty() || columns.size()>150) { throw new IllegalArgumentException("基线列无效。"); }
        StringBuilder sql = new StringBuilder("SELECT ");
        for (int i=0;i<columns.size();i++) {
            String column = columns.get(i);
            if (!column.matches("[a-z_][a-z0-9_]{0,63}")) { throw new IllegalArgumentException("基线列无效。"); }
            if (i>0) { sql.append(","); }
            sql.append('"').append(column).append('"');
        }
        return sql.append(" FROM \"").append(table).append("\" LIMIT 100001").toString();
    }
}
