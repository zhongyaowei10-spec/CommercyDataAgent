package com.commerce.dataagent.integration.query;

import com.commerce.dataagent.domain.dto.sql.ValidatedSql;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="COMMERCE_BUSINESS_IT",matches="true")
class ReadOnlyQueryClientTest {
    private final ReadOnlyQueryClient client=new ReadOnlyQueryClient(true,
        "jdbc:mysql://127.0.0.1:13319/commerce_query","commerce_query","query-test","commerce");

    @Test void readsApprovedViewWithDecimalAndNeverFallsBackToWriter() {
        assertFalse(client.execute(new ValidatedSql("SELECT id,total_amount FROM q_orders ORDER BY id",List.of(),"commerce_query")).rows().isEmpty());
        assertThrows(IllegalStateException.class,()->new ReadOnlyQueryClient(true,
            "jdbc:mysql://127.0.0.1:13319/commerce","commerce","commerce-test","commerce"));
        assertThrows(IllegalStateException.class,()->new ReadOnlyQueryClient(false,"","","","commerce").execute(
            new ValidatedSql("SELECT id FROM q_orders",List.of(),"commerce_query")));
    }
    @Test void timesOutAndClosesTheSlowQuery() {
        long start=System.nanoTime();
        // 单独测试执行器的取消契约；正常候选的SLEEP会更早被AST策略拒绝。
        assertThrows(IllegalStateException.class,()->client.execute(new ValidatedSql("SELECT SLEEP(10)",List.of(),"commerce_query")));
        assertTrue((System.nanoTime()-start)/1_000_000<8500);
        assertFalse(client.execute(new ValidatedSql("SELECT id FROM q_orders LIMIT 1",List.of(),"commerce_query")).rows().isEmpty());
    }
    @Test void reportsTruncatedResultsAtOneThousandRows() {
        String sql="WITH RECURSIVE n AS (SELECT 1 AS x UNION ALL SELECT x+1 FROM n WHERE x<1000) SELECT a.x FROM n a JOIN n b ON a.x=b.x OR a.x=b.x+1";
        assertTrue(client.execute(new ValidatedSql(sql,List.of(),"commerce_query")).truncated());
    }
}
