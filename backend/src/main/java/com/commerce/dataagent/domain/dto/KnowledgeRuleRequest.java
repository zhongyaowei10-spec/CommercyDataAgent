package com.commerce.dataagent.domain.dto;

import lombok.Getter;
import lombok.Setter;

/** 指定草稿修订下的指标规则修改请求。 */
@Getter
@Setter
public class KnowledgeRuleRequest {
    /** 草稿修订号，更新或构建时用于检测并发修改。 */
    private long revision;
    /** 本次新增或修改的指标规则。 */
    private MetricRuleDTO rule;
}
