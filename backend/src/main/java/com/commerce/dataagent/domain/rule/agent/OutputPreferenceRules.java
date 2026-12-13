package com.commerce.dataagent.domain.rule.agent;
import com.commerce.dataagent.domain.dto.agent.*;
/** 每轮独立的输出规则；模型不能修改界面明确选择。 */
public class OutputPreferenceRules {
    public void validateRequest(AgentTurnRequest request) {
        if (request == null) { throw new IllegalArgumentException("请求不能为空。"); }
        Boolean sql = request.getReturnSql();
        Boolean result = request.getReturnQueryResult();
        if ((sql == null) != (result == null) || (Boolean.FALSE.equals(sql) && Boolean.FALSE.equals(result))) {
            throw new IllegalArgumentException("请同时指定有效输出选项。");
        }
    }
    public OutputPreference resolve(AgentTurnRequest request, ChatIntentResult intent, OutputPreference pending) {
        validateRequest(request);
        if (request.getReturnSql() != null) { return new OutputPreference(request.getReturnSql(), request.getReturnQueryResult(), PreferenceSource.UI); }
        TextOutputPreference text = intent.getTextOutputPreference();
        if (text == TextOutputPreference.CONFLICT) { throw new IllegalArgumentException("请确认仅生成 SQL 还是执行查询。"); }
        if (text == TextOutputPreference.SQL_ONLY) { return new OutputPreference(true, false, PreferenceSource.TEXT); }
        if (text == TextOutputPreference.RESULT_ONLY) { return new OutputPreference(false, true, PreferenceSource.TEXT); }
        if (text == TextOutputPreference.BOTH) { return new OutputPreference(true, true, PreferenceSource.TEXT); }
        if (pending != null) { return new OutputPreference(pending.getReturnSql(), pending.getReturnQueryResult(), PreferenceSource.PENDING); }
        return new OutputPreference(true, intent.getAction() != ChatAction.GENERATE_SQL, PreferenceSource.DEFAULT);
    }
}
