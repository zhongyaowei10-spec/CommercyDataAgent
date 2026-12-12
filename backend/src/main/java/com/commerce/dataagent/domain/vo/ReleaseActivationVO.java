package com.commerce.dataagent.domain.vo;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/** 候选发布生效的校验结果，供管理员确认影响范围。 */
@Getter
@Setter
public class ReleaseActivationVO {
    /** 对应的知识或指标规则快照版本。 */
    private String version;
    /** 发布操作完成后的当前生效规则版本。 */
    private String activeVersion;
    // 保留既有 isActive() 契约，其他 boolean 属性沿用 getX 命名。
    /** 该候选或发布版本当前是否为生效版本。 */
    @Getter(AccessLevel.NONE)
    private boolean active;
    /** 发布前完成验证的代表性问法数量。 */
    private int representativeQuestions;
    /** 发布前用于验证候选知识可检索性的命中数量。 */
    private int visibleHits;
    /** 按指标记录的候选与当前版本对账说明。 */
    private Map<String, String> reconciliation = new LinkedHashMap<>();

    public boolean isActive() {
        return active;
    }
}
