package com.commerce.dataagent.integration.chat;

import com.commerce.dataagent.domain.dto.sql.SqlCandidate;
import com.commerce.dataagent.domain.dto.sql.SqlModelInput;

public interface SqlIntentModel {
    SqlCandidate generate(SqlModelInput input);
}
