package com.commerce.dataagent.domain.dto.evaluation;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 审核后的参考结果列语义，名称用于定位，类型族与单位用于列校验。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvaluationReferenceColumn {
    private String name;
    private String type;
    private String unit;
}
