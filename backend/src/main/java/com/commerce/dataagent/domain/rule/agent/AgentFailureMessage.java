package com.commerce.dataagent.domain.rule.agent;

/** 保存和读取失败轮次时只使用固定提示，避免将模型候选或底层异常写入历史。 */
public final class AgentFailureMessage {
    private AgentFailureMessage() {
    }

    /** 未知失败码使用通用提示，禁止回显原始文本。 */
    public static String forCode(String code) {
        switch (String.valueOf(code)) {
            case "CHAT_REPLY_UNAVAILABLE":
                return "聊天回复暂不可用，请重试。";
            case "CHAT_MODEL_FORMAT_OR_UNAVAILABLE":
                return "意图解析暂不可用，请显式重试。";
            case "RULES_UNAVAILABLE":
                return "规则暂不可用，请重试。";
            case "RETRIEVAL_UNAVAILABLE":
                return "口径知识暂不可用，请重试。";
            case "BUDGET_EXHAUSTED":
                return "本轮预算已耗尽，请重试。";
            case "QUERY_UNAVAILABLE":
                return "查询失败或超时，请重试。";
            case "REPAIR_EXHAUSTED":
            case "UNCHANGED_CANDIDATE":
                return "未能修正查询，请调整问法后重试。";
            default:
                return "查询暂不可用，请重试。";
        }
    }
}
