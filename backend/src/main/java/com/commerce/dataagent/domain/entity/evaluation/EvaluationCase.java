package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;

/** 评测Case单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationCase {
    private Long id;
    private Long datasetVersionId;
    private String caseKey;
    private String question;
    private String expectedBehavior;
    private String split;
    private String definitionJson;
    private Instant createdAt;
}
