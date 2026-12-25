package com.commerce.dataagent.exception;

import java.sql.SQLException;

/** 执行失败仅向图暴露稳定分类，不把原始SQL或数据库消息放进反馈。 */
public final class SqlQueryFailure extends IllegalStateException {
    private final String code;
    public SqlQueryFailure(String code) { super("只读查询失败。"); this.code=code; }
    public String getCode() { return code; }
    public static SqlQueryFailure classify(Throwable failure) {
        Throwable current=failure;
        for (int i=0;i<16 && current!=null;i++) {
            if (current instanceof SQLException sql) {
                String state=sql.getSQLState();
                if ("57014".equals(state) || "55P03".equals(state)) { return new SqlQueryFailure("QUERY_TIMEOUT"); }
                if ("42501".equals(state) || "25006".equals(state)) { return new SqlQueryFailure("QUERY_PERMISSION_DENIED"); }
                if ("42703".equals(state) || "42P01".equals(state) || "3F000".equals(state) || "3D000".equals(state)) { return new SqlQueryFailure("QUERY_CATALOG_MISMATCH"); }
                if (state!=null && state.startsWith("22")) { return new SqlQueryFailure("QUERY_PARAMETER_ERROR"); }
            }
            current=current.getCause();
        }
        return new SqlQueryFailure("QUERY_UNAVAILABLE");
    }
}
