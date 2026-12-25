package com.commerce.dataagent.service.business;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** 各模块分别装载到隔离库，使用真实迁移和独立 SQL 对账，不调用待评测模型。 */
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_EVAL_IT",matches="true")
class EvaluationModulesTest {
    @Test void allGeneratedModulesMigrateAndKeepInventoryAndFundsConsistent() throws Exception {

        Map<String,String> modules=new LinkedHashMap<>();
        modules.put("golden","golden-v1");modules.put("coverage","coverage-v1");
        for(String module:new String[]{"calendar","catalog-change","stock-edge","historical-gap","zero-and-tie","retry-race","governance","release"}) {
            modules.put(module.replace('-','_'),module);
        }
        for(Map.Entry<String,String> module:modules.entrySet()) {
            String moduleKey=module.getValue().equals("golden-v1")?"golden-v1-core":module.getValue().equals("coverage-v1")?"coverage-v1-core":"golden-v1-"+module.getValue();
            String schema=EvaluationDatasetLoader.load(moduleKey);
            try(Connection connection=com.commerce.dataagent.service.evaluation.PgEvaluationTestSupport.admin(schema);
                    Statement statement=connection.createStatement()) {
                statement.execute("SET search_path=pg_catalog,evaluation_facts");
                assertEquals(0,BusinessMigrationTest.number(statement,"SELECT COUNT(*) FROM skus s WHERE s.stock_quantity<>(SELECT SUM(m.stock_delta) FROM inventory_movements m WHERE m.sku_id=s.id) OR s.reserved_quantity<>(SELECT SUM(m.reserved_delta) FROM inventory_movements m WHERE m.sku_id=s.id)"),schema);
                assertEquals(0,BusinessMigrationTest.number(statement,"SELECT COUNT(*) FROM order_events e JOIN orders o ON o.id=e.order_id WHERE e.amount<>o.total_amount"),schema);
                assertEquals(0,BusinessMigrationTest.number(statement,"SELECT COUNT(*) FROM orders o WHERE o.total_amount<>(SELECT SUM(i.unit_price*i.quantity) FROM order_items i WHERE i.order_id=o.id)"),schema);
                assertEquals(0,BusinessMigrationTest.number(statement,"SELECT COUNT(*) FROM (SELECT sku_id,sequence_no,stock_before,reserved_before,LAG(stock_after) OVER(PARTITION BY sku_id ORDER BY sequence_no) AS prior_stock,LAG(reserved_after) OVER(PARTITION BY sku_id ORDER BY sequence_no) AS prior_reserved FROM inventory_movements) balances WHERE sequence_no>1 AND (stock_before<>prior_stock OR reserved_before<>prior_reserved)"),schema);
            }
        }
    }
}
