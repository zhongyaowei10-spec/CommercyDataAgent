package com.commerce.dataagent.integration.chat;
import com.commerce.dataagent.domain.dto.sql.*;
/** SqlAgent 独立的候选生成模型，无执行工具。 */
public interface SqlIntentModel { SqlAgentResult generate(SqlModelInput input); }
