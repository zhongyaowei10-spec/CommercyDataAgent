package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import tools.jackson.databind.json.JsonMapper;

/** 仅在整对完成安全检查后使用。用于判重的值不进入模型反馈。 */
public final class SqlRepairCandidate {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SqlRepairCandidate() { }

    public static String fingerprint(SqlCandidate candidate) {
        try {
            byte[] content = JSON.writeValueAsBytes(copy(candidate, true));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    public static SqlCandidate redacted(SqlCandidate candidate) {
        return copy(candidate, false);
    }

    private static SqlCandidate copy(SqlCandidate original, boolean hash) {
        SqlCandidate safe = new SqlCandidate();
        try {
            safe.setSql(CCJSqlParserUtil.parse(original.getSql(), p -> p.withTimeOut(1000)).toString());
        } catch (Exception invalid) {
            throw new IllegalArgumentException("候选无法规范化。");
        }
        for (SqlParameter parameter : original.getParameters()) {
            SqlParameter copy = new SqlParameter();
            copy.setType(parameter.getType());
            if (hash) {
                copy.setValue(parameter.getValue());
            }
            safe.getParameters().add(copy);
        }
        if (hash) {
            safe.setMetricChecks(original.getMetricChecks());
        }
        if (original.getComparison() != null) {
            safe.setComparison(copy(original.getComparison(), hash));
        }
        return safe;
    }
}
