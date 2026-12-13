package com.commerce.dataagent.domain.dto.agent;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
/** 只收 JSON 布尔，不影响其他接口的兼容解码。 */
public class StrictBooleanDeserializer extends ValueDeserializer<Boolean> {
    @Override public Boolean deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() == JsonToken.VALUE_TRUE) { return true; }
        if (parser.currentToken() == JsonToken.VALUE_FALSE) { return false; }
        throw new IllegalArgumentException("输出选项必须为布尔值。");
    }
}
