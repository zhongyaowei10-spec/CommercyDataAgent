package com.commerce.dataagent.integration.chat;
import com.commerce.dataagent.domain.dto.agent.*;
import java.time.Clock;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
/** 仅显式测试profile的确定性替身；不能作为真实模型验收证据。 */
@Component
@Profile("agent-model-test")
public class TestChatAgentModel implements ChatAgentModel {
    private final TestAgentIntentModel legacy;
    public TestChatAgentModel(Clock clock){legacy=new TestAgentIntentModel(clock);}
    @Override public ChatIntentResult recognize(String question,ChatContext context){
        ChatIntentResult result=new ChatIntentResult();result.setProtocolVersion(1);result.setQuestion(question);result.setTextOutputPreference(TextOutputPreference.AUTO);
        if(question.equals("你好") || question.contains("SQL是什么") || question.contains("SQL 是什么") || question.equals("谢谢")) {
            result.setIntent(ChatIntent.CHAT);result.setAction(ChatAction.CHAT);return result;
        }
        AgentIntentCandidate values=legacy.parse(question,context.getPendingConditions()==null ? context.getConfirmed() : context.getPendingConditions(),List.of());
        // 测试夹具中固定的已发布别名，不参与生产模型识别。
        if(question.contains("候选专用别名") || question.contains("这周收了") || question.contains("成交付了")){values.setMetric("paidAmount");values.getOverrides().add("metric");}
        if(question.contains("复购") || question.contains("新客")){values.setMetric("repeatPurchase");values.getOverrides().add("metric");}
        java.util.regex.Matcher date=java.util.regex.Pattern.compile("(\\d{4})年(\\d{1,2})月(\\d{1,2})日").matcher(question);
        if(date.find()){values.setStartDate(java.time.LocalDate.of(Integer.parseInt(date.group(1)),Integer.parseInt(date.group(2)),Integer.parseInt(date.group(3))));values.setEndDate(values.getStartDate());values.getOverrides().add("time");}
        result.setIntent(ChatIntent.BUSINESS);
        result.setAction("EXPLAIN".equals(values.getIntent()) ? ChatAction.EXPLAIN : "CLARIFY".equals(values.getIntent()) ? ChatAction.CLARIFY : ChatAction.QUERY);
        if(question.contains("生成") && question.toUpperCase(Locale.ROOT).contains("SQL")){result.setIntent(ChatIntent.SQL_GENERATION);result.setAction(ChatAction.GENERATE_SQL);}
        if(question.contains("只返回数据") || question.contains("只返回结果")){result.setTextOutputPreference(TextOutputPreference.RESULT_ONLY);}
        if(question.contains("只生成") || question.contains("不要执行")){result.setTextOutputPreference(TextOutputPreference.SQL_ONLY);}
        if(question.contains("必须查询") && question.contains("不要执行")){result.setTextOutputPreference(TextOutputPreference.CONFLICT);}
        result.getConditionPatch().setValues(values);result.getConditionPatch().setChangedFields(new ArrayList<>(values.getOverrides()));
        if(result.getAction()==ChatAction.CLARIFY){result.setMissingFields(List.of("metric"));}
        if(question.contains("不限制品类")){result.getConditionPatch().getChangedFields().remove("category");result.getConditionPatch().setClearedFields(List.of("category"));}
        return result;
    }
    @Override public String reply(String question,ChatContext context){return question.contains("SQL") ? "SQL 是用于管理和查询关系数据库的语言。" : "你好，可以和我聊天、解释业务口径或查询数据。";}
}
