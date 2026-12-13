package com.commerce.dataagent.domain.dto.sql;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
@tools.jackson.databind.annotation.JsonDeserialize(using=SqlParameterDeserializer.class)
public class SqlParameter {
    private SqlParameterType type;
    private String value;
}
