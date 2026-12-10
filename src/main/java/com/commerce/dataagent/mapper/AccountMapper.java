package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.po.AccountCredentialsPO;
import java.util.Optional;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AccountMapper {

    @Select("""
            SELECT username, password_hash, account_role
            FROM accounts
            WHERE username = #{username}
            """)
    @ConstructorArgs({
            @Arg(column = "username", javaType = String.class),
            @Arg(column = "password_hash", javaType = String.class),
            @Arg(column = "account_role", javaType = String.class)
    })
    Optional<AccountCredentialsPO> findByUsername(@Param("username") String username);
}
