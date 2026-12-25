package com.commerce.dataagent.domain.rule.evaluation;

import java.util.Set;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.util.TablesNamesFinder;

/** 只读视图必须引用当前隔离事实库，防止误配到线上或评测答案表。 */
public final class EvaluationViewBindingRules {
    private static final Set<String> FACTS = Set.of("categories","products","skus","customer_profiles","orders",
            "order_items","order_events","order_refunds","payment_attempts","refund_attempts","order_shipments",
            "order_status_history","inventory_movements");

    public void validate(String definition,String metadataSchema) {
        if (definition == null || definition.length()>24000 || definition.contains("`")) { throw new IllegalArgumentException("隔离视图定义不可核验。"); }
        try {
            Set<String> tables = new TablesNamesFinder().getTables(CCJSqlParserUtil.parse(definition,p -> p.withTimeOut(1000)));
            if (tables.isEmpty()) { throw new IllegalArgumentException("视图未引用隔离事实。"); }
            for (String table : tables) {
                String[] names = table.replace("\"","").split("\\.");
                if (names.length!=2 || !metadataSchema.equals(names[0]) || !FACTS.contains(names[1])) {
                    throw new IllegalArgumentException("视图引用了隔离事实之外的数据。");
                }
            }
        } catch (IllegalArgumentException invalid) { throw invalid; }
        catch (Exception invalid) { throw new IllegalArgumentException("隔离视图定义不可核验。"); }
    }
}
