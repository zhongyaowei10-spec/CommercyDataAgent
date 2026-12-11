package com.commerce.dataagent.integration.chat;

import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 显式测试 profile 的确定性解析替身，不能作为真实模型验收证据。 */
@Component
@Profile("agent-model-test")
public class TestAgentIntentModel implements AgentIntentModel {
    private final Clock clock;
    public TestAgentIntentModel(Clock clock) { this.clock = clock; }

    @Override
    public AgentIntentCandidate parse(String question, AgentConditions context, List<AgentEvidenceVO> evidence) {
        if (question.contains("模型超时")) { throw new IllegalStateException("test timeout"); }
        AgentIntentCandidate result = new AgentIntentCandidate();
        List<String> overrides = new ArrayList<>();
        result.setIntent("QUERY");
        if (question.contains("转化率")) { result.setMetric("conversionRate"); }
        else if (question.contains("销售额")) { result.setIntent("CLARIFY"); overrides.add("metric"); }
        else if (question.contains("退款")) { result.setMetric("refundAmount"); }
        else if (question.contains("订单数")) { result.setMetric("paidOrders"); }
        else if (question.contains("销量") || question.contains("件")) { result.setMetric("quantity"); }
        else if (question.contains("实付") || question.contains("付款金额")) { result.setMetric("paidAmount"); }
        else {
            for (AgentEvidenceVO item : evidence) {
                boolean semanticQuestion = question.contains("收了") || question.contains("成交付了");
                boolean exactAlias = "EXACT_ALIAS".equals(item.getSource());
                if (exactAlias || (semanticQuestion && ("BUSINESS_ALIAS".equals(item.getKnowledgeType())
                        || "QUESTION_EXAMPLE".equals(item.getKnowledgeType())))) {
                    result.setMetric(item.getTargetId()); break;
                }
            }
        }
        if (result.getMetric() != null) { overrides.add("metric"); }
        if (question.contains("哪一天") || question.contains("怎么") || question.contains("口径")) { result.setIntent("EXPLAIN"); }
        if (question.contains("同期") || question.contains("比较")) {
            result.setIntent("COMPARE"); result.setCompare(true); overrides.add("compare");
        }
        if (question.contains("家居")) { result.setCategoryName("家居"); overrides.add("category"); }
        if (question.contains("数码")) { result.setCategoryName("数码"); overrides.add("category"); }
        if (question.contains("全部品类")) { result.setCategoryName(null); overrides.add("category"); }
        if (question.contains("按天")) { result.setGroupBy("DAY"); overrides.add("group"); }
        if (question.contains("品类排行")) { result.setGroupBy("CATEGORY"); overrides.add("group"); }
        if (question.contains("商品排行")) { result.setGroupBy("SKU"); overrides.add("group"); }
        if (question.contains("本周")) { result.setPeriod("THIS_WEEK"); overrides.add("time"); }
        if (question.contains("最近七天")) { result.setPeriod("RECENT_7_DAYS"); overrides.add("time"); }
        if (question.contains("昨天")) {
            LocalDate yesterday = LocalDate.now(clock.withZone(ZoneId.of("Asia/Shanghai"))).minusDays(1);
            result.setStartDate(yesterday); result.setEndDate(yesterday); overrides.add("time");
        }
        Matcher dates = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})").matcher(question);
        if (dates.find()) {
            result.setStartDate(LocalDate.parse(dates.group()));
            result.setEndDate(dates.find() ? LocalDate.parse(dates.group()) : result.getStartDate());
            overrides.add("time");
        }
        result.setOverrides(overrides);
        return result;
    }
}
