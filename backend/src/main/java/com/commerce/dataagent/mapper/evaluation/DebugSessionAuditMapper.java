package com.commerce.dataagent.mapper.evaluation;

import java.time.Instant;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 只记录正文调试授权的受控元数据，不存储或读取任何正文。 */
@Mapper
public interface DebugSessionAuditMapper {

    @Insert("""
            INSERT INTO observability_debug_session_audits
            (approval_id, operator, action, started_at, expires_at, manifest_fingerprint, reason_code)
            VALUES (#{approvalId}, #{operator}, #{action}, #{startedAt}, #{expiresAt},
                    #{manifestFingerprint}, #{reasonCode})
            """)
    int record(@Param("approvalId") String approvalId, @Param("operator") String operator,
            @Param("action") String action, @Param("startedAt") Instant startedAt,
            @Param("expiresAt") Instant expiresAt, @Param("manifestFingerprint") String fingerprint,
            @Param("reasonCode") String reasonCode);
}
