package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.po.checkout.PreviewItemPO;
import com.commerce.dataagent.domain.po.checkout.PreviewPO;
import com.commerce.dataagent.domain.po.checkout.SubmissionPO;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CheckoutPreviewMapper {

    String PREVIEW_COLUMNS = "id, owner_id, address_id, address_revision, address_snapshot::text, "
            + "total_amount, status, expires_at, consumed_order_number";

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "address_id", javaType = long.class),
            @Arg(column = "address_revision", javaType = int.class),
            @Arg(column = "address_snapshot", javaType = String.class),
            @Arg(column = "total_amount", javaType = BigDecimal.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "expires_at", javaType = Instant.class),
            @Arg(column = "consumed_order_number", javaType = String.class)
    })
    @Select("SELECT " + PREVIEW_COLUMNS + " FROM checkout_previews WHERE id = #{id}")
    Optional<PreviewPO> findPreview(long id);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "address_id", javaType = long.class),
            @Arg(column = "address_revision", javaType = int.class),
            @Arg(column = "address_snapshot", javaType = String.class),
            @Arg(column = "total_amount", javaType = BigDecimal.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "expires_at", javaType = Instant.class),
            @Arg(column = "consumed_order_number", javaType = String.class)
    })
    @Select("SELECT " + PREVIEW_COLUMNS + " FROM checkout_previews WHERE id = #{id} FOR UPDATE")
    Optional<PreviewPO> lockPreview(long id);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
            INSERT INTO checkout_previews(owner_id, address_id, address_revision, address_snapshot,
              total_amount, status, expires_at)
            VALUES(#{ownerId}, #{addressId}, #{addressRevision}, CAST(#{addressJson} AS JSONB),
              #{totalAmount}, 'ACTIVE', #{expiresAt}) RETURNING id
            """, affectData = true)
    long insertPreview(@Param("ownerId") long ownerId, @Param("addressId") long addressId,
                       @Param("addressRevision") int addressRevision, @Param("addressJson") String addressJson,
                       @Param("totalAmount") BigDecimal totalAmount, @Param("expiresAt") Instant expiresAt);

    @Insert("INSERT INTO checkout_preview_items(preview_id, cart_item_id, sku_id, item_revision, "
            + "quantity, confirmed_unit_price, line_amount) "
            + "VALUES(#{previewId}, #{cartItemId}, #{skuId}, #{itemRevision}, #{quantity}, #{unitPrice}, #{lineAmount})")
    void insertItem(@Param("previewId") long previewId, @Param("cartItemId") long cartItemId,
                    @Param("skuId") long skuId, @Param("itemRevision") int itemRevision,
                    @Param("quantity") int quantity, @Param("unitPrice") BigDecimal unitPrice,
                    @Param("lineAmount") BigDecimal lineAmount);

    @ConstructorArgs({
            @Arg(column = "cart_item_id", javaType = long.class),
            @Arg(column = "sku_id", javaType = long.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "specification", javaType = String.class),
            @Arg(column = "item_revision", javaType = int.class),
            @Arg(column = "quantity", javaType = int.class),
            @Arg(column = "unit_price", javaType = BigDecimal.class),
            @Arg(column = "line_amount", javaType = BigDecimal.class)
    })
    @Select("SELECT i.cart_item_id, i.sku_id, s.name, s.specification, i.item_revision, i.quantity, "
            + "i.confirmed_unit_price AS unit_price, i.line_amount "
            + "FROM checkout_preview_items i JOIN skus s ON s.id = i.sku_id "
            + "WHERE i.preview_id = #{previewId} ORDER BY i.sku_id")
    List<PreviewItemPO> listItems(long previewId);

    @Update("UPDATE checkout_previews SET status = 'CONSUMED', consumed_order_number = #{orderNumber} "
            + "WHERE id = #{id} AND status = 'ACTIVE'")
    int consume(@Param("id") long id, @Param("orderNumber") String orderNumber);

    @ConstructorArgs({
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "idempotency_key", javaType = String.class),
            @Arg(column = "request_digest", javaType = String.class),
            @Arg(column = "preview_id", javaType = long.class),
            @Arg(column = "order_number", javaType = String.class),
            @Arg(column = "status", javaType = String.class)
    })
    @Select("SELECT owner_id, idempotency_key, request_digest, preview_id, order_number, status "
            + "FROM checkout_submissions WHERE owner_id = #{ownerId} AND idempotency_key = #{key}")
    Optional<SubmissionPO> findSubmission(@Param("ownerId") long ownerId, @Param("key") String key);

    @Insert("INSERT INTO checkout_submissions(owner_id, idempotency_key, request_digest, preview_id, status) "
            + "VALUES(#{ownerId}, #{key}, #{digest}, #{previewId}, 'PENDING')")
    int insertSubmission(@Param("ownerId") long ownerId, @Param("key") String key,
                         @Param("digest") String digest, @Param("previewId") long previewId);

    @Update("UPDATE checkout_submissions SET order_number = #{orderNumber}, status = 'DONE' "
            + "WHERE owner_id = #{ownerId} AND idempotency_key = #{key} AND status = 'PENDING'")
    int completeSubmission(@Param("ownerId") long ownerId, @Param("key") String key,
                           @Param("orderNumber") String orderNumber);
}
