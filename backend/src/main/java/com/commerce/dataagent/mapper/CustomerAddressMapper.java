package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.entity.CustomerAddress;
import java.util.List;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CustomerAddressMapper {

    String COLUMNS = "id, owner_id, recipient, phone, street, is_default, revision, created_at, updated_at";

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "recipient", javaType = String.class),
            @Arg(column = "phone", javaType = String.class),
            @Arg(column = "street", javaType = String.class),
            @Arg(column = "is_default", javaType = boolean.class),
            @Arg(column = "revision", javaType = int.class),
            @Arg(column = "created_at", javaType = java.time.Instant.class),
            @Arg(column = "updated_at", javaType = java.time.Instant.class)
    })
    @Select("SELECT " + COLUMNS + " FROM customer_addresses WHERE owner_id = #{ownerId} ORDER BY created_at, id")
    List<CustomerAddress> listOwned(@Param("ownerId") long ownerId);

    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "owner_id", javaType = long.class),
            @Arg(column = "recipient", javaType = String.class),
            @Arg(column = "phone", javaType = String.class),
            @Arg(column = "street", javaType = String.class),
            @Arg(column = "is_default", javaType = boolean.class),
            @Arg(column = "revision", javaType = int.class),
            @Arg(column = "created_at", javaType = java.time.Instant.class),
            @Arg(column = "updated_at", javaType = java.time.Instant.class)
    })
    @Select("SELECT " + COLUMNS + " FROM customer_addresses WHERE id = #{id} AND owner_id = #{ownerId}")
    CustomerAddress findOwned(@Param("id") long id, @Param("ownerId") long ownerId);

    @Select("SELECT count(*) FROM customer_addresses WHERE owner_id = #{ownerId}")
    int countOwned(@Param("ownerId") long ownerId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
            INSERT INTO customer_addresses (owner_id, recipient, phone, street, is_default)
            VALUES (#{ownerId}, #{recipient}, #{phone}, #{street}, #{isDefault})
            RETURNING id
            """, affectData = true)
    long insert(@Param("ownerId") long ownerId, @Param("recipient") String recipient,
                @Param("phone") String phone, @Param("street") String street,
                @Param("isDefault") boolean isDefault);

    /** 内容编辑递增修订号，修订号不一致即拒绝，避免覆盖其他会话的修改。 */
    @Update("""
            UPDATE customer_addresses
            SET recipient = #{recipient}, phone = #{phone}, street = #{street},
                revision = revision + 1, updated_at = CURRENT_TIMESTAMP(6)
            WHERE id = #{id} AND owner_id = #{ownerId} AND revision = #{revision}
            """)
    int updateContent(@Param("id") long id, @Param("ownerId") long ownerId,
                      @Param("recipient") String recipient, @Param("phone") String phone,
                      @Param("street") String street, @Param("revision") int revision);

    /** 默认标记变化不改变内容修订号，避免仅切换默认就使已有结算预览失效。 */
    @Update("""
            UPDATE customer_addresses SET is_default = TRUE, updated_at = CURRENT_TIMESTAMP(6)
            WHERE id = #{id} AND owner_id = #{ownerId}
            """)
    int markDefault(@Param("id") long id, @Param("ownerId") long ownerId);

    @Update("UPDATE customer_addresses SET is_default = FALSE WHERE owner_id = #{ownerId} AND is_default")
    int clearDefault(@Param("ownerId") long ownerId);

    @Delete("DELETE FROM customer_addresses WHERE id = #{id} AND owner_id = #{ownerId} AND revision = #{revision}")
    int deleteOwned(@Param("id") long id, @Param("ownerId") long ownerId, @Param("revision") int revision);
}
