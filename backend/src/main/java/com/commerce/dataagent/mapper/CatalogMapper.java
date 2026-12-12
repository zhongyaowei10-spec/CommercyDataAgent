package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.po.SkuPO;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CatalogMapper {

    String SKU_DETAILS = """
            SELECT s.id, s.sku_code, s.name, s.category_id, c.name AS category_name,
                   s.unit_price, s.stock_quantity - s.reserved_quantity AS available_quantity
            FROM skus s JOIN categories c ON c.id = s.category_id
            """;

    @Select(SKU_DETAILS + " JOIN products p ON p.id=s.product_id WHERE s.status='ACTIVE' AND p.status='ACTIVE' AND c.active=TRUE ORDER BY s.id LIMIT 500")
    List<SkuPO> list();

    @Select(SKU_DETAILS + " WHERE s.id = #{id} AND s.status='ACTIVE' FOR UPDATE OF s")
    SkuPO lock(@Param("id") long id);

    @Update("""
            UPDATE skus SET reserved_quantity = reserved_quantity + #{quantity}
            WHERE id = #{id} AND stock_quantity - reserved_quantity >= #{quantity}
            """)
    int reserve(@Param("id") long id, @Param("quantity") int quantity);
}
