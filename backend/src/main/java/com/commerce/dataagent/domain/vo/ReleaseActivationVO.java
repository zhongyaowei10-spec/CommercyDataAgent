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
    private String version;
    private String activeVersion;
    // 保留既有 isActive() 契约，其他 boolean 属性沿用 getX 命名。
    @Getter(AccessLevel.NONE)
    private boolean active;
    private int representativeQuestions;
    private int visibleHits;
    private Map<String, String> reconciliation = new LinkedHashMap<>();

    public boolean isActive() {
        return active;
    }
}
