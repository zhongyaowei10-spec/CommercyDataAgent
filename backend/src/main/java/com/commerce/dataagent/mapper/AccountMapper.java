package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.po.AccountCredentialsPO;
import com.commerce.dataagent.domain.po.AccountProfilePO;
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
public interface AccountMapper {

    @Select("""
            SELECT username, password_hash, account_role, credentials_version
            FROM accounts
            WHERE LOWER(username) = LOWER(#{username})
            """)
    @ConstructorArgs({
            @Arg(column = "username", javaType = String.class),
            @Arg(column = "password_hash", javaType = String.class),
            @Arg(column = "account_role", javaType = String.class),
            @Arg(column = "credentials_version", javaType = int.class)
    })
    Optional<AccountCredentialsPO> findByUsername(@Param("username") String username);

    @Select("""
            SELECT id, username, nickname, account_role, credentials_version
            FROM accounts
            WHERE LOWER(username) = LOWER(#{username})
            """)
    @ConstructorArgs({
            @Arg(column = "id", javaType = long.class),
            @Arg(column = "username", javaType = String.class),
            @Arg(column = "nickname", javaType = String.class),
            @Arg(column = "account_role", javaType = String.class),
            @Arg(column = "credentials_version", javaType = int.class)
    })
    Optional<AccountProfilePO> findProfile(@Param("username") String username);

    /** 会话校验按登录名读取当前凭据版本，账号不存在时由调用方按失效处理。 */
    @Select("SELECT credentials_version FROM accounts WHERE LOWER(username) = LOWER(#{username})")
    Optional<Integer> findCredentialsVersion(@Param("username") String username);

    /** 地址维护按顾客串行化，避免并发设置默认地址时互相覆盖。 */
    @Select("SELECT id FROM accounts WHERE LOWER(username) = LOWER(#{username}) AND account_role = 'CUSTOMER' FOR UPDATE")
    Optional<Long> lockCustomerId(@Param("username") String username);

    /** 只读查询顾客账号标识，不加锁。 */
    @Select("SELECT id FROM accounts WHERE LOWER(username) = LOWER(#{username}) AND account_role = 'CUSTOMER'")
    Optional<Long> findCustomerId(@Param("username") String username);

    /** 公开注册只能创建 CUSTOMER，角色不来自请求。 */
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    @Select(value = """
            INSERT INTO accounts (username, password_hash, account_role, nickname, credentials_version)
            VALUES (#{username}, #{passwordHash}, 'CUSTOMER', #{nickname}, 1)
            RETURNING id
            """, affectData = true)
    long insertCustomer(@Param("username") String username, @Param("passwordHash") String passwordHash,
                        @Param("nickname") String nickname);

    /** 注册顾客同步建立经营资料行，使新顾客订单可以参与日常经营查询。 */
    @Insert("""
            INSERT INTO customer_profiles (customer_id, customer_code, registered_at)
            VALUES (#{customerId}, 'CUST-' || #{customerId}, CURRENT_TIMESTAMP(6))
            """)
    int insertCustomerProfile(@Param("customerId") long customerId);

    @Update("""
            UPDATE accounts SET nickname = #{nickname}
            WHERE LOWER(username) = LOWER(#{username}) AND account_role = 'CUSTOMER'
            """)
    int updateNickname(@Param("username") String username, @Param("nickname") String nickname);

    /** 凭据版本条件更新保证并发改密只有一次生效，失败即冲突。 */
    @Update("""
            UPDATE accounts SET password_hash = #{passwordHash}, credentials_version = credentials_version + 1
            WHERE LOWER(username) = LOWER(#{username}) AND credentials_version = #{expectedVersion}
            """)
    int updatePassword(@Param("username") String username, @Param("passwordHash") String passwordHash,
                       @Param("expectedVersion") int expectedVersion);
}
