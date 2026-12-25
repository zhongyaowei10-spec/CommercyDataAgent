package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.po.cart.CartRowPO;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CartMapper {

    String ROWS = """
            SELECT c.id, c.owner_id, c.sku_id, s.sku_code, s.name, cat.name AS category_name,
                   s.specification, c.quantity, c.selected, c.confirmed_unit_price,
                   s.unit_price AS current_unit_price, s.stock_quantity - s.reserved_quantity AS available_quantity,
                   c.revision, s.status AS sku_status, p.status AS product_status, cat.active AS category_active
            FROM cart_items c
            JOIN skus s ON s.id = c.sku_id
            JOIN products p ON p.id = s.product_id
            JOIN categories cat ON cat.id = p.category_id
            """;

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "sku_id", javaType = long.class),
            @Arg(column = "sku_code", javaType = String.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "category_name", javaType = String.class),
            @Arg(column = "specification", javaType = String.class),
            @Arg(column = "quantity", javaType = int.class),
            @Arg(column = "selected", javaType = boolean.class),
            @Arg(column = "confirmed_unit_price", javaType = BigDecimal.class),
            @Arg(column = "current_unit_price", javaType = BigDecimal.class),
            @Arg(column = "available_quantity", javaType = int.class),
            @Arg(column = "revision", javaType = int.class),
            @Arg(column = "sku_status", javaType = String.class),
            @Arg(column = "product_status", javaType = String.class),
            @Arg(column = "category_active", javaType = boolean.class)
    })
    @Select(ROWS + " WHERE c.owner_id = #{ownerId} ORDER BY c.id")
    List<CartRowPO> listOwned(long ownerId);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "sku_id", javaType = long.class),
            @Arg(column = "sku_code", javaType = String.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "category_name", javaType = String.class),
            @Arg(column = "specification", javaType = String.class),
            @Arg(column = "quantity", javaType = int.class),
            @Arg(column = "selected", javaType = boolean.class),
            @Arg(column = "confirmed_unit_price", javaType = BigDecimal.class),
            @Arg(column = "current_unit_price", javaType = BigDecimal.class),
            @Arg(column = "available_quantity", javaType = int.class),
            @Arg(column = "revision", javaType = int.class),
            @Arg(column = "sku_status", javaType = String.class),
            @Arg(column = "product_status", javaType = String.class),
            @Arg(column = "category_active", javaType = boolean.class)
    })
    @Select(ROWS + " WHERE c.owner_id = #{ownerId} AND c.selected FOR UPDATE OF c")
    List<CartRowPO> lockSelected(long ownerId);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "sku_id", javaType = long.class),
            @Arg(column = "sku_code", javaType = String.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "category_name", javaType = String.class),
            @Arg(column = "specification", javaType = String.class),
            @Arg(column = "quantity", javaType = int.class),
            @Arg(column = "selected", javaType = boolean.class),
            @Arg(column = "confirmed_unit_price", javaType = BigDecimal.class),
            @Arg(column = "current_unit_price", javaType = BigDecimal.class),
            @Arg(column = "available_quantity", javaType = int.class),
            @Arg(column = "revision", javaType = int.class),
            @Arg(column = "sku_status", javaType = String.class),
            @Arg(column = "product_status", javaType = String.class),
            @Arg(column = "category_active", javaType = boolean.class)
    })
    @Select(ROWS + " WHERE c.owner_id = #{ownerId} AND c.id = #{id}")
    Optional<CartRowPO> findItem(@Param("ownerId") long ownerId, @Param("id") long id);

    @Select("SELECT id FROM accounts WHERE username = #{username} FOR UPDATE")
    Long lockOwnerId(String username);

    @Select("SELECT id FROM accounts WHERE username = #{username}")
    Long findOwnerId(String username);

    @Select("SELECT count(*) FROM cart_items WHERE owner_id = #{ownerId}")
    int countOwned(long ownerId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
            INSERT INTO cart_items(owner_id, sku_id, quantity, selected, confirmed_unit_price)
            VALUES(#{ownerId}, #{skuId}, #{quantity}, TRUE, #{confirmedPrice}) RETURNING id
            """, affectData = true)
    long insert(@Param("ownerId") long ownerId, @Param("skuId") long skuId,
                @Param("quantity") int quantity, @Param("confirmedPrice") BigDecimal confirmedPrice);

    @Update("UPDATE cart_items SET quantity = #{quantity}, confirmed_unit_price = #{confirmedPrice}, "
            + "revision = revision + 1, updated_at = CURRENT_TIMESTAMP(6) "
            + "WHERE id = #{id} AND owner_id = #{ownerId} AND revision = #{revision}")
    int updateQuantity(@Param("id") long id, @Param("ownerId") long ownerId,
                       @Param("quantity") int quantity, @Param("confirmedPrice") BigDecimal confirmedPrice,
                       @Param("revision") int revision);

    @Update("UPDATE cart_items SET selected = #{selected}, revision = revision + 1, "
            + "updated_at = CURRENT_TIMESTAMP(6) "
            + "WHERE id = #{id} AND owner_id = #{ownerId} AND revision = #{revision}")
    int updateSelected(@Param("id") long id, @Param("ownerId") long ownerId,
                       @Param("selected") boolean selected, @Param("revision") int revision);

    @Update("UPDATE cart_items SET confirmed_unit_price = #{confirmedPrice}, revision = revision + 1, "
            + "updated_at = CURRENT_TIMESTAMP(6) "
            + "WHERE id = #{id} AND owner_id = #{ownerId} AND revision = #{revision}")
    int acceptPrice(@Param("id") long id, @Param("ownerId") long ownerId,
                    @Param("confirmedPrice") BigDecimal confirmedPrice, @Param("revision") int revision);

    @Delete("DELETE FROM cart_items WHERE id = #{id} AND owner_id = #{ownerId} AND revision = #{revision}")
    int deleteOwned(@Param("id") long id, @Param("ownerId") long ownerId, @Param("revision") int revision);

    @Delete("DELETE FROM cart_items WHERE owner_id = #{ownerId} AND selected")
    int deleteSelected(long ownerId);

    @Delete("""
            <script>
            DELETE FROM cart_items WHERE owner_id = #{ownerId} AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int deleteSelectedIds(@Param("ownerId") long ownerId, @Param("ids") List<Long> ids);

    @Select("SELECT s.unit_price FROM skus s WHERE s.id = #{skuId} AND s.status = 'ACTIVE'")
    Optional<BigDecimal> findCurrentPrice(long skuId);
}
