package com.commerce.dataagent.mapper.typehandler;

import java.sql.*;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.postgresql.util.PGobject;

/** 使用 PG vector 类型绑定，拒绝非有限或余弦零向量。 */
public class PgVectorTypeHandler extends BaseTypeHandler<float[]> {
    public static void validate(float[] values, int dimensions) {
        if (values == null || values.length != dimensions || dimensions < 1 || dimensions > 16000) { throw new IllegalArgumentException("向量维度不匹配。"); }
        double norm = 0;
        for (float value : values) {
            if (!Float.isFinite(value)) { throw new IllegalArgumentException("向量必须为有限数值。"); }
            norm += (double) value * value;
        }
        if (norm == 0) { throw new IllegalArgumentException("余弦检索不接受零向量。"); }
    }
    @Override public void setNonNullParameter(PreparedStatement statement, int index, float[] values, JdbcType jdbcType) throws SQLException {
        validate(values, values.length);
        StringBuilder encoded = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) { encoded.append(','); }
            encoded.append(values[i]);
        }
        PGobject vector = new PGobject(); vector.setType("vector"); vector.setValue(encoded.append(']').toString());
        statement.setObject(index, vector);
    }
    @Override public float[] getNullableResult(ResultSet rows, String column) throws SQLException { return decode(rows.getString(column)); }
    @Override public float[] getNullableResult(ResultSet rows, int column) throws SQLException { return decode(rows.getString(column)); }
    @Override public float[] getNullableResult(CallableStatement statement, int column) throws SQLException { return decode(statement.getString(column)); }
    private float[] decode(String value) {
        if (value == null) { return null; }
        String[] parts = value.substring(1, value.length() - 1).split(",");
        float[] result = new float[parts.length];
        for (int i = 0; i < parts.length; i++) { result[i] = Float.parseFloat(parts[i]); }
        validate(result, result.length); return result;
    }
}
