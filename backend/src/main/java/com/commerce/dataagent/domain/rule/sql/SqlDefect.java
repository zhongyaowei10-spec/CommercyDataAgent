package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.SqlValidationFeedback;

/** 只有已证明边界的局部错误可以进入这里。说明全部来自服务端，不携带原始异常或绑定值。 */
public enum SqlDefect {
    SQL_SYNTAX("SQL", "function", "按函数签名传参", "参数个数不合法"),
    ALIAS_REFERENCE("SQL", "qualifier", "使用已声明的表别名", "引用了已取别名的原表名"),
    BIND_COUNT("BIND", "parameters", "按占位符顺序一一绑定", "绑定数量不一致"),
    BIND_TYPE("BIND", "parameterType", "按目录使用LONG整数或INSTANT时间", "STRING"),
    METRIC_AGGREGATION("METRIC", "aggregation", "使用发布规则的聚合及去重方式", "聚合方式不一致"),
    METRIC_TIME_FIELD("METRIC", "timeField", "使用发布规则的时间列", "使用了另一事件时间列");

    private final String category;
    private final String field;
    private final String expected;
    private final String actual;

    SqlDefect(String category, String field, String expected, String actual) {
        this.category = category;
        this.field = field;
        this.expected = expected;
        this.actual = actual;
    }

    public SqlValidationFeedback feedback(SqlValidationFeedback.Target target) {
        SqlValidationFeedback result = new SqlValidationFeedback();
        result.setTarget(target);
        result.setCategory(category);
        result.setErrorCode(name());
        result.setRepairable(SqlLoopPolicy.repairable(this));
        result.setViolationField(field);
        result.setExpected(expected);
        result.setActual(actual);
        result.setRepairInstruction("仅修正指明的问题，保持指标、区间、分组及所有过滤条件，重新提交完整候选。");
        return result;
    }
}
