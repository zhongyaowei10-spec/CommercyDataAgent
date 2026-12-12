package com.commerce.dataagent.integration.chat;

import com.commerce.dataagent.domain.dto.sql.SqlCandidate;
import com.commerce.dataagent.domain.dto.sql.SqlModelInput;

public interface SqlIntentModel {
    /** SQL 模型契约：从有界上下文生成候选 SQL 和口径声明；模型不能决定授权，也不直接访问数据库。 */
    SqlCandidate generate(SqlModelInput input);
}
