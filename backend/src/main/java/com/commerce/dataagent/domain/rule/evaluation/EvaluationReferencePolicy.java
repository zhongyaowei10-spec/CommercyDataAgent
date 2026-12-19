package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.sql.SqlPolicy;
import java.util.*;

/** 仅静态预检参考查询，执行前必须再次绑定隔离库的实际只读目录。 */
public final class EvaluationReferencePolicy {
    private static final SqlCatalogSnapshot CATALOG = new SqlCatalogSnapshot("EVAL-REFERENCE-1", "V1", "evaluation", Map.ofEntries(
            Map.entry("categories", Set.of("id","category_code","name","active","created_at","updated_at")),
            Map.entry("customer_profiles", Set.of("customer_id","customer_code","registered_at")),
            Map.entry("inventory_movements", Set.of("id","sku_id","sequence_no","movement_type","stock_delta","reserved_delta","stock_before","stock_after","reserved_before","reserved_after","order_id","reason_code","occurred_at")),
            Map.entry("order_events", Set.of("order_id","event_type","amount","occurred_at")),
            Map.entry("order_items", Set.of("order_id","sku_id","sku_code","product_name","category_id","category_name","unit_price","quantity","product_id","product_code","specification")),
            Map.entry("order_refunds", Set.of("id","order_id","refund_status","reason_code","requested_amount","requested_at","reviewed_at","completed_at")),
            Map.entry("order_shipments", Set.of("order_id","carrier","shipped_at","received_at")),
            Map.entry("order_status_history", Set.of("id","order_id","sequence_no","from_status","to_status","event_kind","reason_code","occurred_at","recorded_at")),
            Map.entry("orders", Set.of("id","order_number","customer_id","order_status","total_amount","created_at","payment_expires_at","paid_at","closed_at","received_at","close_reason")),
            Map.entry("payment_attempts", Set.of("id","order_id","attempt_no","amount","status","failure_code","requested_at","completed_at","source")),
            Map.entry("products", Set.of("id","product_code","name","category_id","status","created_at","updated_at")),
            Map.entry("refund_attempts", Set.of("id","refund_id","order_id","attempt_no","amount","status","failure_code","requested_at","completed_at","source")),
            Map.entry("skus", Set.of("id","sku_code","name","product_id","category_id","specification","unit_price","status","stock_quantity","reserved_quantity","inventory_version","inventory_opened_at")),
            Map.entry("q_categories", Set.of("id","category_code","name","active","created_at","updated_at")),
            Map.entry("q_customers", Set.of("customer_id","customer_code","registered_at")),
            Map.entry("q_inventory_movements", Set.of("id","sku_id","sequence_no","movement_type","stock_delta","reserved_delta","stock_before","stock_after","reserved_before","reserved_after","order_id","reason_code","occurred_at")),
            Map.entry("q_order_events", Set.of("order_id","event_type","amount","occurred_at")),
            Map.entry("q_order_items", Set.of("order_id","sku_id","sku_code","product_name","category_id","category_name","unit_price","quantity","product_id","product_code","specification")),
            Map.entry("q_order_refunds", Set.of("id","order_id","refund_status","reason_code","requested_amount","requested_at","reviewed_at","completed_at")),
            Map.entry("q_order_shipments", Set.of("order_id","carrier","shipped_at","received_at")),
            Map.entry("q_order_status_history", Set.of("id","order_id","sequence_no","from_status","to_status","event_kind","reason_code","occurred_at","recorded_at")),
            Map.entry("q_orders", Set.of("id","order_number","customer_id","order_status","total_amount","created_at","payment_expires_at","paid_at","closed_at","received_at","close_reason")),
            Map.entry("q_payment_attempts", Set.of("id","order_id","attempt_no","amount","status","failure_code","requested_at","completed_at","source")),
            Map.entry("q_products", Set.of("id","product_code","name","category_id","status","created_at","updated_at")),
            Map.entry("q_refund_attempts", Set.of("id","refund_id","order_id","attempt_no","amount","status","failure_code","requested_at","completed_at","source")),
            Map.entry("q_skus", Set.of("id","sku_code","name","product_id","category_id","specification","unit_price","status","stock_quantity","reserved_quantity","inventory_version","inventory_opened_at"))
    ), List.of(
            new SqlRelation("orders", List.of("customer_id"), "customer_profiles", List.of("customer_id"), "MANY_TO_ONE"),
            new SqlRelation("order_items", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("order_items", List.of("order_id"), "order_events", List.of("order_id"), "MANY_TO_MANY"),
            new SqlRelation("order_items", List.of("sku_id"), "skus", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("order_items", List.of("category_id"), "categories", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("skus", List.of("product_id"), "products", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("skus", List.of("category_id"), "categories", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("products", List.of("category_id"), "categories", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("order_events", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("order_refunds", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("payment_attempts", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("refund_attempts", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("refund_attempts", List.of("refund_id"), "order_refunds", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("order_shipments", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("order_status_history", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("inventory_movements", List.of("order_id"), "orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("inventory_movements", List.of("sku_id"), "skus", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("q_order_items", List.of("order_id"), "q_orders", List.of("id"), "MANY_TO_ONE"),
            new SqlRelation("q_order_events", List.of("order_id"), "q_orders", List.of("id"), "MANY_TO_ONE")
    ), Map.of());

    public void validate(String sql, List<Object> parameters) {
        new SqlPolicy().validate(sql, CATALOG, parameters);
    }
}
