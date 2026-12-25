package com.commerce.dataagent.domain.vo.business;

import java.util.List;

/** 有界查询结果，总数与当前页一并返回。 */
public record PageVO<T>(List<T> items, long total, int offset, int limit) {
}
