package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.AnalyticsRange;
import com.commerce.dataagent.domain.po.AnalyticsBucketPO;
import com.commerce.dataagent.domain.po.AnalyticsDetailPO;
import com.commerce.dataagent.domain.entity.AnalyticsField;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AnalyticsMapper {
    String TIME = """
            <choose>
                <when test="rule.timeField == 'ORDER_CREATED_AT'">o.created_at</when>
                <otherwise>e.occurred_at</otherwise>
            </choose>
            """;
    String VALUE = """
            <choose>
                <when test="rule.valueField == 'QUANTITY'">i.quantity</when>
                <when test="rule.valueField == 'ORDER_ID'">o.id</when>
                <otherwise>i.unit_price * i.quantity</otherwise>
            </choose>
            """;
    String SOURCE = """
            FROM order_events e
            JOIN orders o ON o.id = e.order_id
            JOIN order_items i ON i.order_id = o.id
            WHERE e.event_type = #{rule.eventType}
            AND
            """ + TIME + " &gt;= #{range.start} AND " + TIME + " &lt; #{range.end} " + """
            <if test="query.skuId != null">AND i.sku_id = #{query.skuId}</if>
            <if test="query.categoryId != null">AND i.category_id = #{query.categoryId}</if>
            <if test="rule.skuFilter != null">AND i.sku_id = #{rule.skuFilter}</if>
            <if test="rule.categoryFilter != null">AND i.category_id = #{rule.categoryFilter}</if>
            """;
    String KEY = """
            <choose>
                <when test="group == 'DAY'">TO_CHAR(DATE_TRUNC('day', (
            """ + TIME + """
                    ) AT TIME ZONE 'Asia/Shanghai'), 'YYYY-MM-DD')</when>
                <when test="group == 'CATEGORY'">CAST(i.category_id AS TEXT)</when>
                <when test="group == 'SKU'">CAST(i.sku_id AS TEXT)</when>
                <otherwise>''</otherwise>
            </choose>
            """;

    @Select("SELECT release_version FROM analytics_active_release WHERE singleton_id = 1")
    String activeVersion();

    /** 在事务内锁住生效版本行，保证校验与切换不会交错。 */
    @Select("SELECT release_version FROM analytics_active_release WHERE singleton_id = 1 FOR UPDATE")
    String lockActiveVersion();

    @Update("UPDATE analytics_active_release SET release_version = #{version} WHERE singleton_id = 1")
    int switchActive(@Param("version") String version);

    @Update("UPDATE analytics_releases SET activated_at = COALESCE(activated_at, CURRENT_TIMESTAMP(6)) WHERE version = #{version}")
    int markReleaseActivated(@Param("version") String version);

    @Select("SELECT EXISTS(SELECT 1 FROM analytics_releases WHERE version = #{version})")
    boolean releaseExists(@Param("version") String version);

    @Select("""
            SELECT EXISTS(SELECT 1 FROM analytics_releases r
                WHERE r.version=#{version} AND (r.activated_at IS NOT NULL OR
                    r.version=(SELECT release_version FROM analytics_active_release WHERE singleton_id=1)))
            """)
    boolean releaseReadable(@Param("version") String version);

    @Select("""
            SELECT metric_id AS metricId, label, event_type AS eventType, time_field AS timeField,
                   value_field AS valueField, aggregation, operation, left_metric AS leftMetric, right_metric AS rightMetric,
                   dataset, dimensions, sku_filter AS skuFilter, category_filter AS categoryFilter
            FROM analytics_rules WHERE release_version = #{version} ORDER BY metric_id
            """)
    List<AnalyticsRule> rules(@Param("version") String version);

    @Select("""
            SELECT field_id AS id, label, data_type AS dataType, unit, description FROM analytics_fields ORDER BY field_id
            """)
    List<AnalyticsField> fields();

    @Select("<script>SELECT " + KEY + " AS key, " + """
            <choose>
                <when test="group == 'CATEGORY'">MAX(i.category_name)</when>
                <when test="group == 'SKU'">MAX(i.product_name)</when>
                <otherwise>
            """ + KEY + """
                </otherwise>
            </choose> AS label,
            <choose>
                <when test="rule.aggregation == 'COUNT_DISTINCT'">COUNT(DISTINCT
            """ + VALUE + """
                )</when>
                <when test="rule.aggregation == 'COUNT'">COUNT(
            """ + VALUE + """
                )</when>
                <otherwise>COALESCE(SUM(
            """ + VALUE + """
                ), 0)</otherwise>
            </choose> AS value
            """ + SOURCE + """
            <if test="group != 'TOTAL'">GROUP BY
            """ + KEY + """
            </if>
            ORDER BY value DESC, key ASC LIMIT 1001
            </script>
            """)
    List<AnalyticsBucketPO> aggregate(@Param("rule") AnalyticsRule rule, @Param("range") AnalyticsRange range,
                                      @Param("query") AnalyticsQuery query, @Param("group") String group);

    @Select("""
            <script>
            SELECT o.order_number AS orderNumber, i.sku_id AS skuId, i.sku_code AS skuCode,
                   i.product_name AS productName, i.category_id AS categoryId, i.category_name AS categoryName,
                   i.quantity, i.unit_price * i.quantity AS amount,
            """ + TIME + " AS occurredAt " + SOURCE + """
            ORDER BY
            """ + TIME + """
                DESC, o.id DESC, i.sku_id ASC
            LIMIT #{limit} OFFSET #{query.offset}
            </script>
            """)
    List<AnalyticsDetailPO> details(@Param("rule") AnalyticsRule rule, @Param("range") AnalyticsRange range,
                                   @Param("query") AnalyticsQuery query, @Param("limit") int limit);

    @Select("SELECT MAX(occurred_at) FROM order_events")
    Instant updatedAt();

    @Select("SELECT COUNT(*) FROM orders WHERE order_status = #{status}")
    long pending(@Param("status") String status);

    @Select("""
            SELECT CAST(sku_id AS TEXT) AS key, MAX(product_name) AS label, 0 AS value
            FROM order_items GROUP BY sku_id ORDER BY sku_id
            """)
    List<AnalyticsBucketPO> products();

    @Select("""
            SELECT CAST(category_id AS TEXT) AS key, MAX(category_name) AS label, 0 AS value
            FROM order_items GROUP BY category_id ORDER BY category_id
            """)
    List<AnalyticsBucketPO> categories();
}
