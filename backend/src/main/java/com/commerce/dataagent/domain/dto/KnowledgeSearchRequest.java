package com.commerce.dataagent.domain.dto;

import lombok.Getter;
import lombok.Setter;

/** 候选知识检索条件；知识类型未指定时按当前检索范围处理。 */
@Getter
@Setter
public class KnowledgeSearchRequest {
    /** 用于知识检索的自然语言文本。 */
    private String query;
    /** 知识类别，区分别名、指标定义、字段定义和问法示例等。 */
    private String knowledgeType;
}
