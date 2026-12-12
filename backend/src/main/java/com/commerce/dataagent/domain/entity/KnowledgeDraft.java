package com.commerce.dataagent.domain.entity;

import java.time.Instant;
import lombok.Data;

/**
 * 知识草稿的持久化实体。
 */
@Data
public class KnowledgeDraft {
    /** 知识与指标规则草稿的数据库主键。 */
    private long id;
    /** 该草稿所属的管理员账号标识。 */
    private long ownerId;
    /** 创建草稿时复制的来源规则版本。 */
    private String sourceVersion;
    /** 草稿修订号，更新或构建时用于检测并发修改。 */
    private long revision;
    /** 该记录的创建 UTC 时刻。 */
    private Instant createdAt;
}
