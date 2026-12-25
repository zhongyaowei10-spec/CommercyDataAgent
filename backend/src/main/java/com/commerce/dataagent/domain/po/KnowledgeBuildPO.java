package com.commerce.dataagent.domain.po;

import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** 知识候选构建及发布状态的查询投影，包含操作者和冻结模型信息。 */
@Getter
@Setter
public class KnowledgeBuildPO {
    /** 对应的知识或指标规则快照版本。 */
    private String version;
    /** 知识草稿标识，用于定位候选规则和条目。 */
    private long draftId;
    /** 本次构建冻结的草稿修订号，后续编辑不影响该候选。 */
    private long draftRevision;
    /** 提交索引构建的后台用户名。 */
    private String requestedBy;
    /** 候选索引在排队、构建中、成功或失败阶段的状态。 */
    private String status;
    /** 候选冻结的模型身份，检索前须与当前配置核对。 */
    private String modelId;
    /** 候选冻结的 Embedding 向量维度。 */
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
}
