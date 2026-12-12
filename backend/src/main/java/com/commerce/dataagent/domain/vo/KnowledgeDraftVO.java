package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.MetricRuleDTO;
import java.time.Instant;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** 带修订号的知识草稿快照，供管理员编辑及并发校验。 */
@Getter
@Setter
public class KnowledgeDraftVO {
    private long id;
    private long revision;
    private String sourceVersion;
    private Instant createdAt;
    private List<KnowledgeEntryVO> entries;
    private List<MetricRuleDTO> rules;
}
