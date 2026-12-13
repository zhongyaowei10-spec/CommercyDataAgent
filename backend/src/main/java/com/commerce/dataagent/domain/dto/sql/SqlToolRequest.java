package com.commerce.dataagent.domain.dto.sql;

import java.util.List;

/** 模型只能提议检索。参数按工具名检查，授权与执行留给主图。 */
public record SqlToolRequest(String requestId, String name, Arguments arguments) {
    public static final String BUSINESS = "searchBusinessKnowledge";
    public static final String SCHEMA = "describeAuthorizedSchema";

    /** 两套字段互斥，未使用的字段不出现在模型响应中。 */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record Arguments(String query, List<String> types, Integer topK, List<String> tables, List<String> columns) {
    }
}
