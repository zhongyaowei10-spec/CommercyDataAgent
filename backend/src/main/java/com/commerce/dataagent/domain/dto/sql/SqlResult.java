package com.commerce.dataagent.domain.dto.sql;

import java.time.Instant;
import java.util.List;

public record SqlResult(List<SqlColumn> columns,List<List<Object>> rows,boolean truncated,Instant executedAt,long durationMs) { }
