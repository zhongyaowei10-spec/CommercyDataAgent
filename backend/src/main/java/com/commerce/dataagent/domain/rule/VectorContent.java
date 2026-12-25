package com.commerce.dataagent.domain.rule;

import com.commerce.dataagent.domain.dto.VectorSpace;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 稳定内容摘要用于冻结候选及核对完整性，长度前缀避免正文分隔符歧义。 */
public final class VectorContent {
    private VectorContent() { }
    public static String entry(KnowledgeEntry entry) {
        return VectorSpace.hash(part(entry.getEntryId()) + part(entry.getKnowledgeType()) + part(entry.getTitle())
                + part(entry.getBody()) + part(entry.getTargetId()) + part(entry.getExpectedIntent()));
    }
    public static String digest(List<KnowledgeEntry> entries) {
        if (entries == null || entries.isEmpty() || entries.size() > 10000) { throw new IllegalArgumentException("候选条目数量无效。"); }
        List<KnowledgeEntry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparing(KnowledgeEntry::getEntryId));
        Set<String> ids = new HashSet<>();
        StringBuilder value = new StringBuilder();
        for (KnowledgeEntry entry : sorted) {
            if (entry.getEntryId() == null || entry.getKnowledgeType() == null || entry.getTitle() == null
                    || entry.getBody() == null || !ids.add(entry.getEntryId())) { throw new IllegalArgumentException("候选条目缺失或重复。"); }
            value.append(entry(entry));
        }
        return VectorSpace.hash(value.toString());
    }
    private static String part(String value) { return value == null ? "-1:" : value.length() + ":" + value; }
}
