package com.commerce.dataagent.domain.vo;

import lombok.Getter;
import lombok.Setter;

/** 同一草稿修订下当前规则与候选规则的对比试算结果。 */
@Getter
@Setter
public class KnowledgePreviewVO {
    private long revision;
    private AnalyticsDashboardVO current;
    private AnalyticsDashboardVO candidate;
}
