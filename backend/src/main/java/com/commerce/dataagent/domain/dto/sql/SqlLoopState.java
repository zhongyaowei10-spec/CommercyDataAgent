package com.commerce.dataagent.domain.dto.sql;

import lombok.Getter;
import lombok.Setter;

/** 单轮 SQL 阶段和计数，跨节点传递，禁止跨问题复用。 */
@Getter
@Setter
public class SqlLoopState {
    public enum Phase { INITIAL, AFTER_TOOL, REPAIR }
    public enum NextStep { ANSWER, TOOL, VALIDATE, REPAIR, EXECUTE }

    private Phase phase = Phase.INITIAL;
    private NextStep nextStep = NextStep.ANSWER;
    private int modelCallCount;
    private int generationCount;
    private int toolRoundCount;
    private int toolCallCount;
    private int repairCount;
    private String previousCandidateHash;
    private SqlCandidate previousCandidate;
    private String lastValidationCode;
    private SqlValidationFeedback.Target lastValidationTarget;
    private String terminationReason;
}
