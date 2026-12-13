package com.commerce.dataagent.domain.rule.sql;
import com.commerce.dataagent.domain.dto.sql.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
/** 候选参数先转换为明确绑定类型，禁止依赖 JDBC 的宽松转换。 */
public final class SqlParameters {
    private SqlParameters() { }
    public static List<Object> bind(List<SqlParameter> parameters) {
        if (parameters == null || parameters.size()>200) { throw new IllegalArgumentException("参数无效。"); }
        List<Object> result=new ArrayList<>();
        for (SqlParameter parameter:parameters) {
            if (parameter==null || parameter.getType()==null) { throw new IllegalArgumentException("参数类型缺失。"); }
            String value=parameter.getValue();
            if (parameter.getType()==SqlParameterType.NULL) {
                if (value!=null) { throw new IllegalArgumentException("NULL参数不能携带值。"); }
                result.add(null);continue;
            }
            if (value==null || value.length()>1000) { throw new IllegalArgumentException("参数值无效。"); }
            switch(parameter.getType()) {
                case STRING: result.add(value);break;
                case LONG:
                    if (!value.matches("-?(0|[1-9][0-9]*)")) { throw new IllegalArgumentException("整数无效。"); }
                    result.add(Long.valueOf(value));break;
                case DECIMAL:
                    if (!value.matches("-?[0-9]+(\\.[0-9]+)?")) { throw new IllegalArgumentException("金额无效。"); }
                    result.add(new BigDecimal(value));break;
                case INSTANT: result.add(Instant.parse(value));break;
                case BOOLEAN:
                    if (!Set.of("true","false").contains(value)) { throw new IllegalArgumentException("布尔值无效。"); }
                    result.add(Boolean.valueOf(value));break;
                default: throw new IllegalArgumentException("参数类型无效。");
            }
        }
        return result;
    }
    /** 仅供旧快照兼容；生产模型入口在解码前要求参数对象。 */
    public static SqlParameter legacy(Object value) {
        SqlParameter parameter=new SqlParameter();
        if (value==null) { parameter.setType(SqlParameterType.NULL); }
        else { parameter.setValue(value.toString());parameter.setType(value instanceof Boolean ? SqlParameterType.BOOLEAN : value instanceof Number ? SqlParameterType.DECIMAL : SqlParameterType.STRING); }
        return parameter;
    }
    public static List<SqlParameter> fromLegacy(List<?> values) {
        List<SqlParameter> result=new ArrayList<>();for(Object value:values){result.add(legacy(value));}return result;
    }
}
