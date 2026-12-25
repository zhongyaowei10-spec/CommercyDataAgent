package com.commerce.dataagent.service.analytics;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsRules;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import com.commerce.dataagent.domain.vo.AnalyticsBucketVO;
import com.commerce.dataagent.domain.vo.AnalyticsDashboardVO;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;

/** 在隔离固定账本上验证真实经营 Mapper，不依赖 Agent 生成 SQL。 */
@EnabledIfEnvironmentVariable(named = "COMMERCE_PG_BUSINESS_IT", matches = "true")
class PostgresAnalyticsTest {
    private static final String URL = "jdbc:postgresql://127.0.0.1:15439/commerce_business_test";
    private static final String[] FACTS = {"accounts", "categories", "products", "skus", "customer_profiles", "orders",
            "order_items", "order_shipments", "order_refunds", "payment_attempts", "refund_attempts",
            "order_events", "order_status_history", "inventory_movements"};
    private static final String[] KNOWLEDGE = {"analytics_fields", "analytics_releases", "analytics_active_release",
            "analytics_rules", "analytics_data_coverage"};
    private static SqlSessionFactory factory;
    private SqlSession session;
    private AnalyticsService analytics;

    @BeforeAll
    static void baseline() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "commerce_migrator", "migration-test");
                Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            for (String table : FACTS) {
                sql.execute("CREATE TABLE evaluation_facts." + table + " (LIKE commerce." + table + " INCLUDING ALL)");
            }
            for (String table : KNOWLEDGE) {
                sql.execute("CREATE TABLE evaluation_facts." + table + " (LIKE knowledge." + table + " INCLUDING ALL)");
                sql.executeUpdate("INSERT INTO evaluation_facts." + table + " SELECT * FROM knowledge." + table);
            }
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("evaluation/postgresql/golden-v1-ledger.sql"));
            connection.commit();
        }
        UnpooledDataSource source = new UnpooledDataSource("org.postgresql.Driver",
                URL + "?currentSchema=pg_catalog,evaluation_facts", "commerce_facts", "facts-test");
        Configuration configuration = new Configuration(new Environment("analytics-pg", new JdbcTransactionFactory(), source));
        configuration.addMapper(AnalyticsMapper.class);
        factory = new SqlSessionFactoryBuilder().build(configuration);
    }

    @BeforeEach
    void open() throws Exception {
        session = factory.openSession();
        try (Statement sql = session.getConnection().createStatement()) {
            sql.execute("SET LOCAL timezone='America/Los_Angeles'");
        }
        Clock clock = Clock.fixed(Instant.parse("2026-12-12T04:00:00Z"), ZoneOffset.UTC);
        analytics = new AnalyticsService(session.getMapper(AnalyticsMapper.class), new AnalyticsTimeRanges(clock), new AnalyticsRules(), clock);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    @AfterEach
    void close() { session.close(); SecurityContextHolder.clearContext(); }

    @AfterAll
    static void cleanup() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "commerce_migrator", "migration-test");
                Statement sql = connection.createStatement()) {
            for (String table : KNOWLEDGE) { sql.execute("DROP TABLE evaluation_facts." + table); }
            for (String table : FACTS) { sql.execute("DROP TABLE evaluation_facts." + table); }
        }
    }

    @Test
    void fixedTotalsDayGroupingFiltersAndDetailsUseOriginalAmounts() {
        AnalyticsDashboardVO all = analytics.query(dates("2026-12-01", "2026-12-12"));
        money("1095", all.getMetrics().get("paidAmount"));
        money("279", all.getMetrics().get("refundAmount"));
        money("9", all.getMetrics().get("paidOrders"));
        AnalyticsDashboardVO day = analytics.query(dates("2026-12-09", "2026-12-09"));
        money("537", day.getMetrics().get("paidAmount"));
        assertEquals(1, day.getTrend().size());
        assertEquals("2026-12-09", day.getTrend().getFirst().getKey());
        AnalyticsQuery home = dates("2026-12-09", "2026-12-09");
        home.setCategoryId(1L);
        money("417", analytics.query(home).getMetrics().get("paidAmount"));
        BigDecimal detailTotal = BigDecimal.ZERO;
        for (com.commerce.dataagent.domain.vo.AnalyticsDetailVO detail : analytics.details(home).getItems()) {
            detailTotal = detailTotal.add(detail.getAmount());
        }
        money("417", detailTotal);
    }

    @Test
    void timezoneHalfOpenBoundaryAndRefundDayAreIndependent() {
        AnalyticsQuery exact = new AnalyticsQuery();
        exact.setRangeStart(Instant.parse("2026-12-08T16:05:00Z"));
        exact.setRangeEnd(Instant.parse("2026-12-08T16:05:01Z"));
        money("318", analytics.query(exact).getMetrics().get("paidAmount"));
        exact.setRangeStart(Instant.parse("2026-12-08T16:04:59Z"));
        exact.setRangeEnd(Instant.parse("2026-12-08T16:05:00Z"));
        money("0", analytics.query(exact).getMetrics().get("paidAmount"));
        AnalyticsDashboardVO refundDay = analytics.query(dates("2026-12-10", "2026-12-10"));
        money("210", refundDay.getMetrics().get("paidAmount"));
        money("189", refundDay.getMetrics().get("refundAmount"));
    }

    @Test
    void draftTimeRuleMoves318WithoutChangingActiveRule() {
        AnalyticsQuery query = dates("2026-12-08", "2026-12-08");
        money("0", analytics.query(query).getMetrics().get("paidAmount"));
        List<AnalyticsRule> rules = new java.util.ArrayList<>();
        for (AnalyticsRule published : session.getMapper(AnalyticsMapper.class).rules("V1")) {
            // 草稿是独立对象，不能修改当前会话缓存中的已发布实体。
            AnalyticsRule rule = new AnalyticsRule();
            org.springframework.beans.BeanUtils.copyProperties(published, rule);
            if ("paidAmount".equals(rule.getMetricId())) { rule.setTimeField("ORDER_CREATED_AT"); }
            rules.add(rule);
        }
        money("318", analytics.previewRules(query, rules, "PG-PREVIEW").getMetrics().get("paidAmount"));
        money("0", analytics.query(query).getMetrics().get("paidAmount"));
    }

    @Test
    void emptyRangeAndZeroComparisonKeepNullPercentage() {
        AnalyticsDashboardVO empty = analytics.query(dates("2026-12-20", "2026-12-20"));
        money("0", empty.getMetrics().get("paidAmount"));
        assertTrue(empty.getTrend().isEmpty());
        assertTrue(analytics.details(dates("2026-12-20", "2026-12-20")).getItems().isEmpty());
        AnalyticsQuery query = dates("2026-12-09", "2026-12-09");
        query.setCompare(true);
        AnalyticsDashboardVO comparison = analytics.query(query);
        money("537", comparison.getMetrics().get("paidAmount"));
        money("0", comparison.getComparison().getPreviousMetrics().get("paidAmount"));
        money("537", comparison.getComparison().getPaidDifference());
        assertNull(comparison.getComparison().getPaidChangePercent());
        assertNotNull(comparison.getComparison().getPercentageMessage());
    }

    private static AnalyticsQuery dates(String start, String end) {
        AnalyticsQuery query = new AnalyticsQuery();
        query.setStartDate(LocalDate.parse(start)); query.setEndDate(LocalDate.parse(end));
        return query;
    }

    private static void money(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
