package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.media.MediaAssetDraft;
import com.commerce.dataagent.domain.entity.MediaAsset;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MediaAssetMapper {

    String COLUMNS = "id, provider, object_key, format, byte_size, width, height, sha256, status, "
            + "uploaded_by, failure_reason, created_at, updated_at, product_id, position, bound_at";

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "provider", javaType = String.class),
            @Arg(column = "object_key", javaType = String.class),
            @Arg(column = "format", javaType = String.class),
            @Arg(column = "byte_size", javaType = long.class),
            @Arg(column = "width", javaType = int.class),
            @Arg(column = "height", javaType = int.class),
            @Arg(column = "sha256", javaType = String.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "uploaded_by", javaType = long.class),
            @Arg(column = "failure_reason", javaType = String.class),
            @Arg(column = "created_at", javaType = java.time.Instant.class),
            @Arg(column = "updated_at", javaType = java.time.Instant.class),
            @Arg(column = "product_id", javaType = Long.class),
            @Arg(column = "position", javaType = Integer.class),
            @Arg(column = "bound_at", javaType = java.time.Instant.class)
    })
    @Select("SELECT " + COLUMNS + " FROM media_assets WHERE id = #{id}")
    Optional<MediaAsset> find(long id);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "provider", javaType = String.class),
            @Arg(column = "object_key", javaType = String.class),
            @Arg(column = "format", javaType = String.class),
            @Arg(column = "byte_size", javaType = long.class),
            @Arg(column = "width", javaType = int.class),
            @Arg(column = "height", javaType = int.class),
            @Arg(column = "sha256", javaType = String.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "uploaded_by", javaType = long.class),
            @Arg(column = "failure_reason", javaType = String.class),
            @Arg(column = "created_at", javaType = java.time.Instant.class),
            @Arg(column = "updated_at", javaType = java.time.Instant.class),
            @Arg(column = "product_id", javaType = Long.class),
            @Arg(column = "position", javaType = Integer.class),
            @Arg(column = "bound_at", javaType = java.time.Instant.class)
    })
    @Select("SELECT " + COLUMNS + " FROM media_assets WHERE id = #{id} FOR UPDATE")
    Optional<MediaAsset> lock(long id);

    /** 按资产 ID 升序锁定新旧图集并集，保证所有保存事务锁序一致。 */
    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "provider", javaType = String.class),
            @Arg(column = "object_key", javaType = String.class),
            @Arg(column = "format", javaType = String.class),
            @Arg(column = "byte_size", javaType = long.class),
            @Arg(column = "width", javaType = int.class),
            @Arg(column = "height", javaType = int.class),
            @Arg(column = "sha256", javaType = String.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "uploaded_by", javaType = long.class),
            @Arg(column = "failure_reason", javaType = String.class),
            @Arg(column = "created_at", javaType = java.time.Instant.class),
            @Arg(column = "updated_at", javaType = java.time.Instant.class),
            @Arg(column = "product_id", javaType = Long.class),
            @Arg(column = "position", javaType = Integer.class),
            @Arg(column = "bound_at", javaType = java.time.Instant.class)
    })
    @Select("""
            <script>
            SELECT id, provider, object_key, format, byte_size, width, height, sha256, status,
                   uploaded_by, failure_reason, created_at, updated_at, product_id, position, bound_at
            FROM media_assets WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR UPDATE
            </script>
            """)
    List<MediaAsset> lockIds(@Param("ids") Collection<Long> ids);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
            INSERT INTO media_assets(provider, object_key, format, byte_size, width, height, sha256, status, uploaded_by)
            VALUES('LOCAL', #{draft.objectKey}, #{draft.format}, #{draft.byteSize}, #{draft.width},
                   #{draft.height}, #{draft.sha256}, #{draft.status}, #{draft.uploadedBy})
            RETURNING id
            """, affectData = true)
    long insert(@Param("draft") MediaAssetDraft draft);

    @Update("UPDATE media_assets SET status = #{status}, failure_reason = NULL, updated_at = CURRENT_TIMESTAMP(6) "
            + "WHERE id = #{id} AND status = #{expected}")
    int updateStatus(@Param("id") long id, @Param("expected") String expected, @Param("status") String status);

    // 只允许 UPLOADING 转为失败；若清理已把资产置为 DELETING/DELETED，不能被补偿覆盖。
    @Update("UPDATE media_assets SET status = 'UPLOAD_FAILED', failure_reason = #{reason}, "
            + "updated_at = CURRENT_TIMESTAMP(6) WHERE id = #{id} AND status = 'UPLOADING'")
    void markUploadFailed(@Param("id") long id, @Param("reason") String reason);

    @Select("SELECT id FROM accounts WHERE username = #{username}")
    Long findAccountId(String username);

    @Select("SELECT count(*) FROM media_assets WHERE id = #{assetId} AND product_id IS NOT NULL")
    int referenceCount(long assetId);

    /** 整体解绑当前商品的所有图片，保留同一事务内已读取的原 bound_at 用于重绑。 */
    @Update("UPDATE media_assets SET product_id = NULL, position = NULL, bound_at = NULL, "
            + "status = 'READY_UNBOUND', updated_at = CURRENT_TIMESTAMP(6) "
            + "WHERE product_id = #{productId} AND status = 'READY_BOUND'")
    int detachAll(long productId);

    @Update("UPDATE media_assets SET product_id = #{productId}, position = #{position}, "
            + "bound_at = #{boundAt}, status = 'READY_BOUND', updated_at = CURRENT_TIMESTAMP(6) "
            + "WHERE id = #{assetId} AND status = 'READY_UNBOUND' AND product_id IS NULL")
    int bind(@Param("assetId") long assetId, @Param("productId") long productId,
             @Param("position") int position, @Param("boundAt") Instant boundAt);
}
