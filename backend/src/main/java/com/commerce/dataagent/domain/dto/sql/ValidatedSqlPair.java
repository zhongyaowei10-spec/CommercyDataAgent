package com.commerce.dataagent.domain.dto.sql;

/** 同期存在时两条均已通过校验，缺一不可。 */
public record ValidatedSqlPair(ValidatedSql current, ValidatedSql comparison) { }
