package com.commerce.dataagent.domain.dto.sql;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
public class SqlTaskFilter {
    private String field;
    private SqlFilterOperator operator;
    private SqlParameterType type;
    private List<SqlParameter> values = new ArrayList<>();
}
