package com.commerce.dataagent.domain.vo;

import lombok.Getter;
import lombok.Setter;

/** 同一草稿修订下当前规则与候选规则的对比试算结果。 */
@Getter
@Setter
public class KnowledgePreviewVO {
    /** 草稿修订号，更新或构建时用于检测并发修改。 */
    private long revision;
    /** 使用当前生效规则得到的对照看板。 */
    private AnalyticsDashboardVO current;
    /** 使用当前草稿规则试算的看板，不会切换正式生效版本。 */
    private AnalyticsDashboardVO candidate;
}
