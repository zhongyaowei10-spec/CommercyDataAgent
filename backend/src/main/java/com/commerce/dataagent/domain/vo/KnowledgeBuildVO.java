package com.commerce.dataagent.domain.vo;

import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/** 候选构建与生效状态视图，冻结模型身份用于校验索引兼容性。 */
@Getter
@Setter
public class KnowledgeBuildVO {
    /** 对应的知识或指标规则快照版本。 */
    private String version;
    /** 知识草稿标识，用于定位候选规则和条目。 */
    private long draftId;
    /** 本次构建冻结的草稿修订号，后续编辑不影响该候选。 */
    private long draftRevision;
    /** 提交索引构建的后台用户名。 */
    private String requestedBy;
    /** 向前端展示的候选索引构建状态。 */
    private String status;
    /** 候选冻结的模型身份，模型及维度变化后须重新构建。 */
    private String modelId;
    /** 候选索引采用的 Embedding 向量维度。 */
    private int dimensions;
    /** 不可变 PG 检索空间身份，关联模型、端点、度量、算法与 namespace。 */
    private String spaceId;
    /** 冻结候选条目的稳定内容摘要。 */
    private String contentDigest;
    /** 索引构建已尝试的次数。 */
    private int attempts;
    /** 本次索引构建完成的知识条目数。 */
    private int indexedCount;
    /** 构建失败的受控错误说明，不含供应商敏感响应。 */
    private String error;
    /** 该记录的创建 UTC 时刻。 */
    private Instant createdAt;
    /** 索引构建结束的 UTC 时刻，成功或失败均可记录。 */
    private Instant completedAt;
    /** 该候选正式生效的 UTC 时刻，尚未生效时为空。 */
    private Instant activatedAt;
    /** 执行版本生效操作的管理员用户名。 */
    private String activatedBy;
    /** 发布生效验证失败的原因，失败时原生效版继续服务。 */
    private String activationError;
    // 保留既有 isActive() 契约，其他 boolean 属性沿用 getX 命名。
    /** 该候选或发布版本当前是否为生效版本。 */
    @Getter(AccessLevel.NONE)
    private boolean active;

    public boolean isActive() {
        return active;
    }
}
