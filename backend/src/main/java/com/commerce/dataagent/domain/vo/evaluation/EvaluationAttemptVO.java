package com.commerce.dataagent.domain.vo.evaluation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 尝试历史快照；显式重试与重评分会保留旧尝试及旧成绩。 */
@Data
public class EvaluationAttemptVO {
    private Long id;
    private String kind;
    private Integer attemptNo;
    private String status;
    private String errorCode;
    private Instant createdAt;
    private List<EvaluationScoreVO> scores = new ArrayList<>();
}
