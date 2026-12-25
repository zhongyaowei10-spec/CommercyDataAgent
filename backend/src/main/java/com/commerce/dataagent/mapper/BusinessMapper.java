package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.business.CatalogQuery;
import com.commerce.dataagent.domain.dto.business.CatalogRequest;
import com.commerce.dataagent.domain.po.business.InventoryPO;
import com.commerce.dataagent.domain.vo.business.ProductAdminVO;
import com.commerce.dataagent.domain.vo.business.SkuAdminVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface BusinessMapper {
    @Select("SELECT id,stock_quantity AS \"stockQuantity\",reserved_quantity AS \"reservedQuantity\",inventory_version AS \"inventoryVersion\" FROM skus WHERE id=#{id} FOR UPDATE")
    InventoryPO lockStock(long id);

    @Select("SELECT movement_type,stock_delta,reserved_delta,order_id,reason_code,remark FROM inventory_movements WHERE sku_id=#{sku} AND idempotency_key=#{key}")
    Map<String,Object> movement(@Param("sku") long sku, @Param("key") String key);

    @Update("UPDATE skus SET stock_quantity=#{stock},reserved_quantity=#{reserved},inventory_version=inventory_version+1,updated_at=#{time} WHERE id=#{id} AND inventory_version=#{version}")
    int stock(@Param("id") long id, @Param("stock") int stock, @Param("reserved") int reserved,
              @Param("version") long version, @Param("time") Instant time);

    @Insert("""
        INSERT INTO inventory_movements(sku_id,sequence_no,movement_type,stock_delta,reserved_delta,
          stock_before,stock_after,reserved_before,reserved_after,order_id,source_type,source_id,
          idempotency_key,reason_code,remark,actor_id,actor_type,occurred_at)
        VALUES(#{before.id},#{before.inventoryVersion}+1,#{type},#{delta},#{reservedDelta},
          #{before.stockQuantity},#{after},#{before.reservedQuantity},#{reservedAfter},#{order},
          #{source},#{key},#{key},#{reason},#{remark},
          (SELECT id FROM accounts WHERE username=#{actor}),#{actorType},#{time})
        """)
    void addMovement(@Param("before") InventoryPO before, @Param("type") String type, @Param("delta") int delta,
        @Param("reservedDelta") int reservedDelta, @Param("after") int after, @Param("reservedAfter") int reservedAfter,
        @Param("order") Long order, @Param("key") String key, @Param("reason") String reason,
        @Param("remark") String remark, @Param("actor") String actor, @Param("actorType") String actorType,
        @Param("source") String source, @Param("time") Instant time);

    @Select("SELECT account_role FROM accounts WHERE username=#{name}")
    String actorRole(String name);

    @Select("SELECT id,category_code AS code,name,active,sort_order AS \"sortOrder\" FROM categories ORDER BY sort_order, id LIMIT 200")
    List<Map<String,Object>> categories();
    @Select("SELECT id,product_code AS code,name,description,category_id AS \"categoryId\",status FROM products ORDER BY id DESC LIMIT 200")
    List<Map<String,Object>> products();
    @Select("SELECT id,sku_code AS code,name,product_id AS \"productId\",category_id AS \"categoryId\",specification,unit_price AS \"unitPrice\",status,stock_quantity AS stock,reserved_quantity AS reserved,stock_quantity-reserved_quantity AS available FROM skus ORDER BY id DESC LIMIT 200")
    List<Map<String,Object>> skus();
    @Select("SELECT id,sequence_no AS \"sequenceNo\",movement_type AS type,stock_delta AS \"stockDelta\",reserved_delta AS \"reservedDelta\",stock_after AS \"stockAfter\",reserved_after AS \"reservedAfter\",order_id AS \"orderId\",reason_code AS reason,occurred_at AS \"occurredAt\" FROM inventory_movements WHERE sku_id=#{sku} AND id>#{after} ORDER BY id LIMIT 100")
    List<Map<String,Object>> movements(@Param("sku") long sku, @Param("after") long after);

    @Select("SELECT id,active FROM categories WHERE id=#{id} FOR UPDATE")
    Map<String,Object> lockCategory(long id);
    @Select("SELECT id,category_id,status FROM products WHERE id=#{id} FOR UPDATE")
    Map<String,Object> lockProduct(long id);
    @Select("SELECT id,category_id,product_id FROM skus WHERE id=#{id}")
    Map<String,Object> reference(long id);
    @Select("SELECT category_id FROM products WHERE id=#{id}")
    Long productCategory(long id);
    /** PG 原子返回新增主键，不依赖连接级的最后插入状态；同时清理查询缓存。 */
    @Options(flushCache=Options.FlushCachePolicy.TRUE)
    @Select(value="INSERT INTO categories(category_code,name,sort_order,created_at) VALUES(#{code},#{name},#{sortOrder},CURRENT_TIMESTAMP(6)) RETURNING id", affectData=true)
    long createCategory(CatalogRequest request);
    @Update("UPDATE categories SET name=#{name},active=#{active},sort_order=#{sortOrder},updated_at=CURRENT_TIMESTAMP(6) WHERE id=#{id}")
    int updateCategory(@Param("id") long id, @Param("name") String name, @Param("active") boolean active,
                       @Param("sortOrder") int sortOrder);
    @Options(flushCache=Options.FlushCachePolicy.TRUE)
    @Select(value="INSERT INTO products(product_code,name,description,category_id,status,created_at) VALUES(#{code},#{name},#{description},#{categoryId},#{status},CURRENT_TIMESTAMP(6)) RETURNING id", affectData=true)
    long createProduct(CatalogRequest request);
    @Update("UPDATE products SET name=#{r.name},description=#{r.description},category_id=#{r.categoryId},status=#{r.status},revision=revision+1,updated_at=CURRENT_TIMESTAMP(6) WHERE id=#{id}")
    int updateProduct(@Param("id") long id, @Param("r") CatalogRequest request);
    @Select("SELECT id FROM skus WHERE product_id=#{id} ORDER BY id FOR UPDATE")
    List<Long> lockProductSkus(long id);
    @Update("UPDATE skus SET category_id=#{category},updated_at=CURRENT_TIMESTAMP(6) WHERE product_id=#{id}")
    void productCategoryChanged(@Param("id") long id, @Param("category") long category);
    @Options(flushCache=Options.FlushCachePolicy.TRUE)
    @Select(value="""
        INSERT INTO skus(sku_code,name,product_id,category_id,specification,unit_price,status,
          stock_quantity,reserved_quantity,created_at,inventory_opened_at)
        VALUES(#{r.code},#{r.name},#{r.productId},#{r.categoryId},#{r.specification},#{r.unitPrice},#{r.status},0,0,#{time},#{time}) RETURNING id
        """, affectData=true)
    long createSku(@Param("r") CatalogRequest request, @Param("time") Instant time);
    @Update("UPDATE skus SET name=#{r.name},specification=#{r.specification},unit_price=#{r.unitPrice},status=#{r.status},updated_at=CURRENT_TIMESTAMP(6) WHERE id=#{id}")
    int updateSku(@Param("id") long id, @Param("r") CatalogRequest request);

    String PRODUCT_FILTER = """
            FROM products p JOIN categories c ON c.id = p.category_id
            WHERE (p.name ILIKE #{query.pattern} ESCAPE '\\' OR p.product_code ILIKE #{query.pattern} ESCAPE '\\')
              AND (CAST(#{query.categoryId} AS BIGINT) IS NULL OR p.category_id = CAST(#{query.categoryId} AS BIGINT))
              AND (CAST(#{query.status} AS VARCHAR) IS NULL OR p.status = CAST(#{query.status} AS VARCHAR))
            """;

    String SKU_FILTER = """
            FROM skus s JOIN products p ON p.id = s.product_id JOIN categories c ON c.id = p.category_id
            WHERE (s.name ILIKE #{query.pattern} ESCAPE '\\' OR s.sku_code ILIKE #{query.pattern} ESCAPE '\\')
              AND (CAST(#{query.categoryId} AS BIGINT) IS NULL OR p.category_id = CAST(#{query.categoryId} AS BIGINT))
              AND (CAST(#{query.status} AS VARCHAR) IS NULL OR s.status = CAST(#{query.status} AS VARCHAR))
            """;

    @Select("SELECT count(*) " + PRODUCT_FILTER)
    long countProducts(@Param("query") CatalogQuery query);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "code", javaType = String.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "description", javaType = String.class),
            @Arg(column = "category_id", javaType = long.class),
            @Arg(column = "category_name", javaType = String.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "revision", javaType = int.class),
            @Arg(column = "created_at", javaType = Instant.class)
    })
    @Select("SELECT p.id, p.product_code AS code, p.name, p.description, p.category_id, c.name AS category_name, "
            + "p.status, p.revision, p.created_at " + PRODUCT_FILTER
            + "ORDER BY p.created_at DESC NULLS LAST, p.id DESC LIMIT #{query.limit} OFFSET #{query.offset}")
    List<ProductAdminVO> listProducts(@Param("query") CatalogQuery query);

    @Select("SELECT count(*) " + SKU_FILTER)
    long countSkus(@Param("query") CatalogQuery query);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "code", javaType = String.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "product_id", javaType = long.class),
            @Arg(column = "product_name", javaType = String.class),
            @Arg(column = "category_id", javaType = long.class),
            @Arg(column = "category_name", javaType = String.class),
            @Arg(column = "specification", javaType = String.class),
            @Arg(column = "unit_price", javaType = BigDecimal.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "stock", javaType = int.class),
            @Arg(column = "reserved", javaType = int.class),
            @Arg(column = "available", javaType = int.class)
    })
    @Select("SELECT s.id, s.sku_code AS code, s.name, s.product_id, p.name AS product_name, p.category_id, "
            + "c.name AS category_name, s.specification, s.unit_price, s.status, "
            + "s.stock_quantity AS stock, s.reserved_quantity AS reserved, "
            + "s.stock_quantity - s.reserved_quantity AS available " + SKU_FILTER
            + "ORDER BY s.id DESC LIMIT #{query.limit} OFFSET #{query.offset}")
    List<SkuAdminVO> listSkus(@Param("query") CatalogQuery query);

    @Select("SELECT count(*) FROM products p JOIN media_assets a ON a.id = p.primary_asset_id "
            + "AND a.product_id = p.id AND a.status = 'READY_BOUND' WHERE p.id = #{productId}")
    int primaryImageCount(long productId);

    @Select("SELECT count(*) FROM skus WHERE product_id = #{productId} AND status = 'ACTIVE'")
    int activeSkuCount(long productId);

    @Select("SELECT c.active FROM categories c JOIN products p ON p.category_id = c.id WHERE p.id = #{productId}")
    Boolean categoryActive(long productId);

    @Select("SELECT id FROM products WHERE lower(product_code) = lower(#{code})")
    Long findProductCodeOwner(String code);

    @Select("SELECT id FROM skus WHERE lower(sku_code) = lower(#{code})")
    Long findSkuCodeOwner(String code);

    @Select("SELECT count(*) FROM inventory_movements WHERE sku_id = #{sku} AND id > #{after} "
            + "AND (CAST(#{from} AS TIMESTAMPTZ) IS NULL OR occurred_at >= CAST(#{from} AS TIMESTAMPTZ)) AND (CAST(#{to} AS TIMESTAMPTZ) IS NULL OR occurred_at < CAST(#{to} AS TIMESTAMPTZ))")
    long countMovements(@Param("sku") long sku, @Param("after") long after,
                        @Param("from") Instant from, @Param("to") Instant to);

    @Select("SELECT id, sequence_no AS \"sequenceNo\", movement_type AS type, stock_delta AS \"stockDelta\", "
            + "reserved_delta AS \"reservedDelta\", stock_after AS \"stockAfter\", reserved_after AS \"reservedAfter\", "
            + "order_id AS \"orderId\", reason_code AS reason, source_id AS \"sourceId\", "
            + "occurred_at AS \"occurredAt\" "
            + "FROM inventory_movements WHERE sku_id = #{sku} AND id > #{after} "
            + "AND (CAST(#{from} AS TIMESTAMPTZ) IS NULL OR occurred_at >= CAST(#{from} AS TIMESTAMPTZ)) AND (CAST(#{to} AS TIMESTAMPTZ) IS NULL OR occurred_at < CAST(#{to} AS TIMESTAMPTZ)) "
            + "ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<Map<String, Object>> movementsPaged(@Param("sku") long sku, @Param("after") long after,
                                             @Param("from") Instant from, @Param("to") Instant to,
                                             @Param("limit") int limit, @Param("offset") int offset);
}
