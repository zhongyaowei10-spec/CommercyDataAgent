package com.commerce.dataagent.mapper.evaluation;

import java.util.List;
import java.util.Map;

/**
 * 将已通过只读策略的参考 SQL 转为 MyBatis 参数绑定文本，并加结果行数与超时上限。
 *
 * <p>该提供者不拼接业务值：所有占位符都映射为 #{parameters[i]}，且拒绝 MyBatis 表达式、
 * 注释与占位符数量不一致的文本，防止网页输入逃逸到连接或写操作。
 */
public final class EvaluationReferenceSql {
    public static final int MAX_ROWS = 5000;

    private EvaluationReferenceSql() {
    }

    public static String select(Map<String, Object> args) {
        String sql = args.get("sql") == null ? null : String.valueOf(args.get("sql"));
        @SuppressWarnings("unchecked")
        List<Object> parameters = (List<Object>) args.get("parameters");
        return bounded(sql, parameters == null ? List.of() : parameters);
    }

    /** 公开绑定转换供服务预检与单元测试复用，输出仍是受控只读查询。 */
    public static String bounded(String sql, List<Object> parameters) {
        if (sql == null || sql.isBlank() || sql.length() > 24000) {
            throw new IllegalArgumentException("参考查询无效。");
        }
        if (sql.contains("#{") || sql.contains("${") || sql.contains("--") || sql.contains("/*") || sql.contains("@") || sql.contains(";") || sql.contains("`") || sql.contains("$")) {
            throw new IllegalArgumentException("参考查询包含不受支持的表达式或注释。");
        }
        StringBuilder bound = new StringBuilder(sql.length() + 32);
        int parameterIndex = 0;
        char quote = 0;
        for (int index = 0; index < sql.length(); index++) {
            char current = sql.charAt(index);
            if (quote != 0) {
                bound.append(current);
                if (current == quote) {
                    if (index + 1 < sql.length() && sql.charAt(index + 1) == quote) {
                        bound.append(quote);
                        index++;
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (current == '\'' || current == '"' || current == '`') {
                quote = current;
                bound.append(current);
                continue;
            }
            if (current == '?') {
                if (parameterIndex >= parameters.size()) {
                    throw new IllegalArgumentException("参考查询占位符多于参数。");
                }
                bound.append("#{parameters[").append(parameterIndex).append("],jdbcType=OTHER}");
                parameterIndex++;
                continue;
            }
            bound.append(current);
        }
        if (quote != 0 || parameterIndex != parameters.size()) {
            throw new IllegalArgumentException("参考查询参数数量不匹配。");
        }
        return "SELECT * FROM (" + bound + ") AS evaluation_reference LIMIT " + (MAX_ROWS + 1);
    }
}
