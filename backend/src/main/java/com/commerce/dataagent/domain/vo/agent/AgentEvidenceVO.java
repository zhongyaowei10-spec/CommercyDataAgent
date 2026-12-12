package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 问数使用的知识证据，保留来源及版本以供结果追溯。 */
@Getter
@Setter
public class AgentEvidenceVO {
    private String entryId;
    private String knowledgeType;
    private String title;
    private String body;
    private String targetId;
    private String version;
    private String source;
}
