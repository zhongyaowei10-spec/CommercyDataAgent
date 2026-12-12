package com.commerce.dataagent.domain.dto;

import lombok.Getter;
import lombok.Setter;

/** 指定草稿修订下的指标规则修改请求。 */
@Getter
@Setter
public class KnowledgeRuleRequest {
    private long revision;
    private MetricRuleDTO rule;
}
