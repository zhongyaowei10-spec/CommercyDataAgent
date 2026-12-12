package com.commerce.dataagent.domain.dto;

import lombok.Getter;
import lombok.Setter;

/** 候选知识检索条件；知识类型未指定时按当前检索范围处理。 */
@Getter
@Setter
public class KnowledgeSearchRequest {
    private String query;
    private String knowledgeType;
}
