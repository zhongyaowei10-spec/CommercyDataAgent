package com.commerce.dataagent.domain.dto.sql;
/** 数据覆盖声明，不含业务行。 */
public record SqlCoverage(String domain, boolean complete) { }
