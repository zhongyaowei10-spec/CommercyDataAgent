package com.commerce.dataagent.domain.dto.sql;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SqlAgentResult {
    private Integer protocolVersion;
    private SqlGenerationStatus status;
    private SqlCandidate candidate;
    private List<String> missingFields = new ArrayList<>();
    @With
    private List<com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO> evidence = new ArrayList<>();
    private String failureCode;
    private List<SqlToolRequest> toolRequests = new ArrayList<>();
}
