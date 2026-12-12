package com.commerce.dataagent.domain.dto;

import lombok.Getter;
import lombok.Setter;

/** 草稿修订条件，用于校验操作是否基于当前草稿。 */
@Getter
@Setter
public class KnowledgeRevision {
    /** 草稿修订号，更新或构建时用于检测并发修改。 */
    private long revision;
}
