package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.po.ProductMediaItemPO;
import java.util.List;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 商品图片归属与主图只读/主图修订访问；归属与排序直接来自 media_assets。 */
@Mapper
public interface ProductMediaMapper {

    String ITEM_COLUMNS = "a.id AS asset_id, a.object_key, a.format, a.width, a.height, "
            + "a.position, (p.primary_asset_id = a.id) AS is_primary";

    @ConstructorArgs({
            @Arg(column = "asset_id", javaType = long.class),
            @Arg(column = "object_key", javaType = String.class),
            @Arg(column = "format", javaType = String.class),
            @Arg(column = "width", javaType = int.class),
            @Arg(column = "height", javaType = int.class),
            @Arg(column = "position", javaType = int.class),
            @Arg(column = "is_primary", javaType = boolean.class)
    })
    @Select("SELECT " + ITEM_COLUMNS + " FROM media_assets a JOIN products p ON p.id = a.product_id "
            + "WHERE a.product_id = #{productId} AND a.status = 'READY_BOUND' "
            + "ORDER BY a.position, a.id")
    List<ProductMediaItemPO> listItems(long productId);

    @Select("SELECT revision FROM products WHERE id = #{productId}")
    Integer findRevision(long productId);

    @Select("SELECT revision FROM products WHERE id = #{productId} FOR UPDATE")
    Integer lockRevision(long productId);

    @Update("UPDATE products SET primary_asset_id = NULL WHERE id = #{productId}")
    int clearPrimary(long productId);

    @Update("UPDATE products SET primary_asset_id = #{primaryAssetId}, revision = #{revision} + 1, "
            + "updated_at = CURRENT_TIMESTAMP(6) WHERE id = #{productId} AND revision = #{revision}")
    int setPrimaryAndBump(@Param("productId") long productId, @Param("primaryAssetId") Long primaryAssetId,
                          @Param("revision") int revision);

    @Select("SELECT product_id FROM media_assets WHERE id = #{assetId}")
    Long boundProduct(long assetId);

    @Select("SELECT p.id FROM media_assets a JOIN products p ON p.id = a.product_id "
            + "JOIN categories c ON c.id = p.category_id "
            + "WHERE a.id = #{assetId} AND a.status = 'READY_BOUND' AND p.status = 'ACTIVE' AND c.active LIMIT 1")
    Long publishedProduct(long assetId);
}
