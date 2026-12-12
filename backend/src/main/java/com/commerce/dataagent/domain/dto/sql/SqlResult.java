package com.commerce.dataagent.domain.dto.sql;

import java.time.Instant;
import java.util.List;

/**
 * 已执行 SQL 的有界结果快照，历史展示时直接复用。
 *
 * @param columns 查询结果的列说明，按输出顺序排列。
 * @param rows 按列顺序排列的查询结果行，保留实际 NULL 值。
 * @param truncated 结果是否因行数或字节上限被截断。
 * @param executedAt 查询执行器记录的本次调用起始 UTC 时刻。
 * @param durationMs 只读执行器调用耗时，含连接与读取，单位毫秒。
 */
public record SqlResult(List<SqlColumn> columns,List<List<Object>> rows,boolean truncated,Instant executedAt,long durationMs) { }
