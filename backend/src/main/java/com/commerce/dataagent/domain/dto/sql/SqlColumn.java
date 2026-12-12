package com.commerce.dataagent.domain.dto.sql;

/**
 * SQL 结果列的名称、类型和业务单位。
 *
 * @param name 查询输出列名或别名，用于结果表头。
 * @param type JDBC 返回的真实数据库列类型。
 * @param unit 结果列的业务单位，如 CNY、单、件；不确定时为空。
 */
public record SqlColumn(String name,String type,String unit) { }
