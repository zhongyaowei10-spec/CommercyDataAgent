package com.commerce.dataagent.domain.dto.sql;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.*;
/** 旧历史参数兼容；新模型参数在适配器边界强制对象格式。 */
public class SqlParameterDeserializer extends ValueDeserializer<SqlParameter> {
    @Override public SqlParameter deserialize(JsonParser parser, DeserializationContext context) {
        JsonNode node=parser.readValueAsTree();
        if (!node.isObject()) {
            Object value=node.isNull() ? null : node.isBoolean() ? node.booleanValue() : node.isNumber() ? node.decimalValue() : node.asText();
            SqlParameter legacy=new SqlParameter();
            legacy.setType(value==null ? SqlParameterType.NULL : value instanceof Boolean ? SqlParameterType.BOOLEAN : value instanceof Number ? SqlParameterType.DECIMAL : SqlParameterType.STRING);
            legacy.setValue(value==null ? null : value.toString());return legacy;
        }
        if (!node.hasNonNull("type") || !node.get("type").isString() || !node.has("value") || (!node.get("value").isString() && !node.get("value").isNull())) {
            throw new IllegalArgumentException("参数对象无效。");
        }
        SqlParameter parameter=new SqlParameter();parameter.setType(SqlParameterType.valueOf(node.get("type").asText()));
        parameter.setValue(node.get("value").isNull() ? null : node.get("value").asText());return parameter;
    }
}
