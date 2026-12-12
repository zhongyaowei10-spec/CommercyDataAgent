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
    /** 当前知识草稿标识。 */
    private long id;
    /** 草稿修订号，更新或构建时用于检测并发修改。 */
    private long revision;
    /** 创建草稿时复制的来源规则版本。 */
    private String sourceVersion;
    /** 该记录的创建 UTC 时刻。 */
    private Instant createdAt;
    /** 当前草稿的知识条目列表。 */
    private List<KnowledgeEntryVO> entries;
    /** 当前草稿的指标规则列表。 */
    private List<MetricRuleDTO> rules;
}
