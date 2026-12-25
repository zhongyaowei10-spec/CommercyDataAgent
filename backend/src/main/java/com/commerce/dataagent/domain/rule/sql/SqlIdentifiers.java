package com.commerce.dataagent.domain.rule.sql;

import java.util.Locale;

/** PG 未引用名称折叠为小写，引用名称仅接受规范小写，禁止静默删除反引号。 */
final class SqlIdentifiers {
    private SqlIdentifiers() { }
    static String identifier(String name) {
        if (name == null || name.indexOf('`') >= 0) { throw new IllegalArgumentException("SQL标识符无效。"); }
        String result = name;
        if (name.startsWith("\"") && name.endsWith("\"")) {
            result = name.substring(1, name.length() - 1);
            if (!result.equals(result.toLowerCase(Locale.ROOT))) { throw new IllegalArgumentException("引用标识符必须为规范小写。"); }
        } else { result = result.toLowerCase(Locale.ROOT); }
        if (!result.matches("[a-z_][a-z0-9_]{0,62}")) { throw new IllegalArgumentException("SQL标识符无效。"); }
        return result;
    }
}
