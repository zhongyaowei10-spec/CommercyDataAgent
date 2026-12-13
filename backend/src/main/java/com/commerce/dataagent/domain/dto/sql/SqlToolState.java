package com.commerce.dataagent.domain.dto.sql;

import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import java.util.*;
import lombok.Getter;
import lombok.Setter;

/** 首轮可见证据与补查工作区，仅在当前图运行时保留。 */
@Getter
@Setter
public class SqlToolState {
    private SqlModelInput initialInput;
    private List<AgentEvidenceVO> evidence = new ArrayList<>();
    private List<SqlToolRequest> pendingToolCalls = new ArrayList<>();
    private Set<String> requestedKeys = new LinkedHashSet<>();
    private List<Result> toolResults = new ArrayList<>();
    private List<KnowledgeEntry> additionalEvidence = new ArrayList<>();
    private SqlCatalogSnapshot additionalCatalog;
    private List<Call> toolCallRecords = new ArrayList<>();

    public record Result(String requestId, String name, String status, List<String> evidenceIds,
                         List<String> schemaRefs, int addedCount) { }

    public record Call(String name, String status, long durationMillis, int addedCount) { }
}
