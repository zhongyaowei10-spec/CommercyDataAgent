package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.SqlValidationFeedback;

/** 整对完成安全检查后才能将局部错误交给主图。 */
public final class SqlValidationException extends IllegalArgumentException {
    private final SqlValidationFeedback feedback;

    public SqlValidationException(SqlDefect defect, SqlValidationFeedback.Target target) {
        super(defect.name());
        feedback = defect.feedback(target);
    }

    public SqlValidationFeedback feedback() {
        return feedback;
    }
}
