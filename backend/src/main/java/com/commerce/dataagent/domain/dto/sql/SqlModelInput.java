package com.commerce.dataagent.domain.dto.sql;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 提供给 SQL 模型的有界输入，不赋予模型数据库权限。
 *
 * @param question 用户当前轮次提交的自然语言问题。
 * @param asOf 当前轮固定的统计截止时刻，用于解释相对日期。
 * @param context 有界会话历史、已确认条件、同版规则及数据覆盖声明。
 * @param catalog 仅包含本轮获准表列和关系的目录上下文。
 * @param knowledge 本轮召回的目录与业务知识正文，不含评测标准答案。
 * @param timeoutSeconds 本次模型调用允许占用的时间预算，单位秒。
 */
public record SqlModelInput(String question,Instant asOf,Map<String,Object> context,
        SqlCatalogSnapshot catalog,List<String> knowledge,int timeoutSeconds) { }
