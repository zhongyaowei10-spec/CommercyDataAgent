package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.business.CatalogRequest;
import com.commerce.dataagent.domain.po.business.InventoryPO;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface BusinessMapper {
    @Select("SELECT id,stock_quantity AS stockQuantity,reserved_quantity AS reservedQuantity,inventory_version AS inventoryVersion FROM skus WHERE id=#{id} FOR UPDATE")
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

    @Select("SELECT id,category_code AS code,name,active FROM categories ORDER BY id LIMIT 200")
    List<Map<String,Object>> categories();
    @Select("SELECT id,product_code AS code,name,description,category_id AS categoryId,status FROM products ORDER BY id DESC LIMIT 200")
    List<Map<String,Object>> products();
    @Select("SELECT id,sku_code AS code,name,product_id AS productId,category_id AS categoryId,specification,unit_price AS unitPrice,status,stock_quantity AS stock,reserved_quantity AS reserved,stock_quantity-reserved_quantity AS available FROM skus ORDER BY id DESC LIMIT 200")
    List<Map<String,Object>> skus();
    @Select("SELECT id,sequence_no AS sequenceNo,movement_type AS type,stock_delta AS stockDelta,reserved_delta AS reservedDelta,stock_after AS stockAfter,reserved_after AS reservedAfter,order_id AS orderId,reason_code AS reason,occurred_at AS occurredAt FROM inventory_movements WHERE sku_id=#{sku} AND id>#{after} ORDER BY id LIMIT 100")
    List<Map<String,Object>> movements(@Param("sku") long sku, @Param("after") long after);

    @Select("SELECT id,active FROM categories WHERE id=#{id} FOR UPDATE")
    Map<String,Object> lockCategory(long id);
    @Select("SELECT id,category_id,status FROM products WHERE id=#{id} FOR UPDATE")
    Map<String,Object> lockProduct(long id);
    @Select("SELECT id,category_id,product_id FROM skus WHERE id=#{id}")
    Map<String,Object> reference(long id);
    @Select("SELECT category_id FROM products WHERE id=#{id}")
    Long productCategory(long id);
    @Insert("INSERT INTO categories(category_code,name,created_at) VALUES(#{code},#{name},CURRENT_TIMESTAMP(6))")
    void createCategory(CatalogRequest request);
    @Update("UPDATE categories SET name=#{name},active=#{active},updated_at=CURRENT_TIMESTAMP(6) WHERE id=#{id}")
    int updateCategory(@Param("id") long id, @Param("name") String name, @Param("active") boolean active);
    @Insert("INSERT INTO products(product_code,name,description,category_id,status,created_at) VALUES(#{code},#{name},#{description},#{categoryId},#{status},CURRENT_TIMESTAMP(6))")
    void createProduct(CatalogRequest request);
    @Update("UPDATE products SET name=#{r.name},description=#{r.description},category_id=#{r.categoryId},status=#{r.status},updated_at=CURRENT_TIMESTAMP(6) WHERE id=#{id}")
    int updateProduct(@Param("id") long id, @Param("r") CatalogRequest request);
    @Select("SELECT id FROM skus WHERE product_id=#{id} ORDER BY id FOR UPDATE")
    List<Long> lockProductSkus(long id);
    @Update("UPDATE skus SET category_id=#{category},updated_at=CURRENT_TIMESTAMP(6) WHERE product_id=#{id}")
    void productCategoryChanged(@Param("id") long id, @Param("category") long category);
    @Insert("""
        INSERT INTO skus(sku_code,name,product_id,category_id,specification,unit_price,status,
          stock_quantity,reserved_quantity,created_at,inventory_opened_at)
        VALUES(#{r.code},#{r.name},#{r.productId},#{r.categoryId},#{r.specification},#{r.unitPrice},#{r.status},0,0,#{time},#{time})
        """)
    void createSku(@Param("r") CatalogRequest request, @Param("time") Instant time);
    @Select("SELECT LAST_INSERT_ID()")
    long lastId();
    @Update("UPDATE skus SET name=#{r.name},specification=#{r.specification},unit_price=#{r.unitPrice},status=#{r.status},updated_at=CURRENT_TIMESTAMP(6) WHERE id=#{id}")
    int updateSku(@Param("id") long id, @Param("r") CatalogRequest request);
}
