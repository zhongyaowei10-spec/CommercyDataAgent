package com.commerce.dataagent.domain.entity.evaluation;

import lombok.Data;
import java.time.Instant;

/** 评测Dataset单表持久化对象，JSON 字段为冻结配置或证据的原文。 */
@Data
public class EvaluationDataset {
    private Long id;
    private String name;
    private String createdBy;
    private Instant createdAt;
}
