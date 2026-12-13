package com.commerce.dataagent.domain.dto.sql;

import lombok.Getter;
import lombok.Setter;

/** 仅由服务端生成的候选校验反馈。 */
@Getter
@Setter
public class SqlValidationFeedback {
    public enum Target { CURRENT, COMPARISON }

    private Target target;
    private String category;
    private String errorCode;
    private boolean repairable;
    private String violationField;
    private String expected;
    private String actual;
    private String repairInstruction;
}
