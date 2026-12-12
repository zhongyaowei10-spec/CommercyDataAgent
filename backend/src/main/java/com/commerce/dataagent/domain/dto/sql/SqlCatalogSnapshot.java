package com.commerce.dataagent.domain.dto.sql;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 同轮固定且不可修改的授权目录。 */
public record SqlCatalogSnapshot(String version, String ruleVersion, String schema,
        Map<String,Set<String>> tables, List<SqlRelation> relations, Map<String,Map<String,String>> types) {
    public SqlCatalogSnapshot {
        Map<String,Set<String>> tableCopy=new LinkedHashMap<>();
        for (Map.Entry<String,Set<String>> entry:tables.entrySet()) { tableCopy.put(entry.getKey(),java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(entry.getValue()))); }
        tables=java.util.Collections.unmodifiableMap(tableCopy); relations=List.copyOf(relations);
        Map<String,Map<String,String>> typeCopy=new LinkedHashMap<>();
        for (Map.Entry<String,Map<String,String>> entry:types.entrySet()) { typeCopy.put(entry.getKey(),java.util.Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue()))); }
        types=java.util.Collections.unmodifiableMap(typeCopy);
    }
}
