package com.commerce.dataagent.domain.rule.agent;
import com.commerce.dataagent.domain.dto.agent.*;
import java.util.*;
/** 校验结构及分支互斥；反序列化成功不等于任务有效。 */
public class ChatProtocolRules {
    private static final Set<String> FIELDS = Set.of("metric", "time", "sku", "category", "compare", "group", "filters");
    public static void validate(ChatIntentResult result) {
        if (result == null || !Integer.valueOf(1).equals(result.getProtocolVersion()) || result.getIntent() == null
                || result.getAction() == null || result.getTextOutputPreference() == null || result.getQuestion() == null
                || result.getQuestion().isBlank() || result.getQuestion().length() > 1000 || result.getConditionPatch() == null || result.getMissingFields() == null) {
            throw new IllegalArgumentException("意图协议无效。");
        }
        for(String field:result.getMissingFields()){if(field==null || !field.matches("[A-Za-z][A-Za-z0-9_.]{0,63}")){throw new IllegalArgumentException("缺项标识无效。");}}
        boolean chat = result.getIntent() == ChatIntent.CHAT;
        if (chat != (result.getAction() == ChatAction.CHAT)
                || (result.getIntent() == ChatIntent.SQL_GENERATION && result.getAction() != ChatAction.GENERATE_SQL && result.getAction() != ChatAction.CLARIFY)
                || (result.getIntent() == ChatIntent.BUSINESS && result.getAction() == ChatAction.GENERATE_SQL)) {
            throw new IllegalArgumentException("意图分支不一致。");
        }
        ConditionPatch patch = result.getConditionPatch();
        if (patch.getValues() == null || patch.getChangedFields() == null || patch.getClearedFields() == null || patch.getFilters() == null
                || !FIELDS.containsAll(patch.getChangedFields()) || !FIELDS.containsAll(patch.getClearedFields())
                || !Collections.disjoint(patch.getChangedFields(), patch.getClearedFields())) {
            throw new IllegalArgumentException("条件补丁无效。");
        }
        if (chat && (!patch.getChangedFields().isEmpty() || !patch.getClearedFields().isEmpty() || !patch.getFilters().isEmpty() || patch.getNewTopic())) {
            throw new IllegalArgumentException("聊天不得更改业务条件。");
        }
    }
}
