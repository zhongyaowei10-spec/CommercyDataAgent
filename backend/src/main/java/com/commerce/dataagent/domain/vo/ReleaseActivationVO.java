package com.commerce.dataagent.domain.vo;

import java.util.LinkedHashMap;
import java.util.Map;

/** 候选发布生效的校验结果，供管理员确认影响范围。 */
public class ReleaseActivationVO {
    private String version;
    private String activeVersion;
    private boolean active;
    private int representativeQuestions;
    private int visibleHits;
    private Map<String, String> reconciliation = new LinkedHashMap<>();

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getActiveVersion() {
        return activeVersion;
    }

    public void setActiveVersion(String activeVersion) {
        this.activeVersion = activeVersion;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public int getRepresentativeQuestions() {
        return representativeQuestions;
    }

    public void setRepresentativeQuestions(int representativeQuestions) {
        this.representativeQuestions = representativeQuestions;
    }

    public int getVisibleHits() {
        return visibleHits;
    }

    public void setVisibleHits(int visibleHits) {
        this.visibleHits = visibleHits;
    }

    public Map<String, String> getReconciliation() {
        return reconciliation;
    }

    public void setReconciliation(Map<String, String> reconciliation) {
        this.reconciliation = reconciliation;
    }
}
