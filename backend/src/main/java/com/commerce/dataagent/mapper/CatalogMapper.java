package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.business.CatalogQuery;
import com.commerce.dataagent.domain.po.SkuPO;
import com.commerce.dataagent.domain.po.storefront.PublicProductPO;
import com.commerce.dataagent.domain.vo.storefront.CategoryVO;
import com.commerce.dataagent.domain.vo.storefront.ProductCardVO;
import com.commerce.dataagent.domain.vo.storefront.SkuOptionVO;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "code", javaType = String.class)
    })
    @Select("SELECT id, name, category_code AS code FROM categories WHERE active ORDER BY sort_order, id")
    List<CategoryVO> listActiveCategories();

    String PUBLIC_BASE = """
        FROM products p
        JOIN categories c ON c.id = p.category_id
        JOIN skus s ON s.product_id = p.id AND s.status = 'ACTIVE'
        JOIN media_assets a ON a.id = p.primary_asset_id AND a.product_id = p.id
            AND a.status = 'READY_BOUND'
        WHERE c.active AND p.status = 'ACTIVE'
        """;

    String PUBLIC_FILTER = PUBLIC_BASE + """
          AND (p.name ILIKE #{query.pattern} ESCAPE '\\'
              OR p.description ILIKE #{query.pattern} ESCAPE '\\')
          AND (CAST(#{query.categoryId} AS BIGINT) IS NULL
              OR p.category_id = CAST(#{query.categoryId} AS BIGINT))
        """;

    @Select("SELECT count(DISTINCT p.id) " + PUBLIC_FILTER)
    long countPublicProducts(@Param("query") CatalogQuery query);

    @ConstructorArgs({
            @Arg(column = "product_id", javaType = long.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "category_id", javaType = long.class),
            @Arg(column = "category_name", javaType = String.class),
            @Arg(column = "primary_image_url", javaType = String.class),
            @Arg(column = "min_price", javaType = BigDecimal.class),
            @Arg(column = "available_quantity", javaType = int.class)
    })
    @Select("SELECT p.id AS product_id, p.name, p.category_id, c.name AS category_name, "
            + "'/api/media/' || a.id AS primary_image_url, MIN(s.unit_price) AS min_price, "
            + "COALESCE(SUM(s.stock_quantity - s.reserved_quantity), 0)::int AS available_quantity "
            + PUBLIC_FILTER
            + "GROUP BY p.id, p.name, p.category_id, c.name, a.id, p.created_at "
            + "ORDER BY p.created_at DESC NULLS LAST, p.id DESC LIMIT #{query.limit} OFFSET #{query.offset}")
    List<ProductCardVO> listPublicProducts(@Param("query") CatalogQuery query);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "description", javaType = String.class),
            @Arg(column = "category_name", javaType = String.class)
    })
    @Select("SELECT p.id, p.name, p.description, c.name AS category_name FROM products p "
            + "JOIN categories c ON c.id = p.category_id "
            + "WHERE p.id = #{productId} AND p.status = 'ACTIVE' AND c.active")
    Optional<PublicProductPO> findPublicProduct(long productId);

    @Select("SELECT '/api/media/' || a.id FROM media_assets a "
            + "WHERE a.product_id = #{productId} AND a.status = 'READY_BOUND' ORDER BY a.position, a.id")
    List<String> listPublicImages(long productId);

    @ConstructorArgs({
            @Arg(column = "sku_id", javaType = long.class),
            @Arg(column = "sku_code", javaType = String.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "specification", javaType = String.class),
            @Arg(column = "unit_price", javaType = BigDecimal.class),
            @Arg(column = "available_quantity", javaType = int.class),
            @Arg(column = "sold_out", javaType = boolean.class)
    })
    @Select("SELECT s.id AS sku_id, s.sku_code, s.name, s.specification, s.unit_price, "
            + "s.stock_quantity - s.reserved_quantity AS available_quantity, "
            + "(s.stock_quantity - s.reserved_quantity) <= 0 AS sold_out "
            + "FROM skus s JOIN products p ON p.id = s.product_id JOIN categories c ON c.id = p.category_id "
            + "WHERE s.product_id = #{productId} AND s.status = 'ACTIVE' AND p.status = 'ACTIVE' AND c.active "
            + "ORDER BY s.id")
    List<SkuOptionVO> listPublicSkus(long productId);

    @ConstructorArgs({
            @Arg(column = "product_id", javaType = long.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "category_id", javaType = long.class),
            @Arg(column = "category_name", javaType = String.class),
            @Arg(column = "primary_image_url", javaType = String.class),
            @Arg(column = "min_price", javaType = BigDecimal.class),
            @Arg(column = "available_quantity", javaType = int.class)
    })
    @Select("""
        SELECT
            p.id AS product_id,
            p.name,
            p.category_id,
            c.name AS category_name,
            '/api/media/' || a.id AS primary_image_url,
            MIN(s.unit_price) AS min_price,
            SUM(s.stock_quantity - s.reserved_quantity)::int
                AS available_quantity
        """ + PUBLIC_BASE + """
          AND s.stock_quantity > s.reserved_quantity
        GROUP BY
            p.id,
            p.name,
            p.category_id,
            c.name,
            a.id
        ORDER BY
            (ROW_NUMBER() OVER (ORDER BY p.id) - 1 + #{weekIndex})
            % COUNT(*) OVER ()
        LIMIT 5
        """)
    List<ProductCardVO> listWeeklyRecommendations(
            @Param("weekIndex") long weekIndex);
}
