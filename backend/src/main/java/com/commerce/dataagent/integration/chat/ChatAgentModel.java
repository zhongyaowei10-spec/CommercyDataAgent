package com.commerce.dataagent.integration.chat;
import com.commerce.dataagent.domain.dto.agent.*;
/** ChatAgent 独立角色；不提供数据库或检索工具。 */
public interface ChatAgentModel {
    ChatIntentResult recognize(String question, ChatContext context);
    String reply(String question, ChatContext context);
}
