package com.commerce.dataagent.domain.dto.sql;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 同轮固定且不可修改的授权目录。
 *
 * @param version SQL 元数据目录版本，如 S1；不代表业务数据快照。
 * @param ruleVersion 该目录绑定的知识与指标规则版本。
 * @param schema SQL 查询使用的独立授权 schema，不能回落到业务写库。
 * @param tables 获准查询的视图及各视图开放列名。
 * @param relations 已声明的表间关联键与关联基数。
 * @param types 按视图、列名记录的 PostgreSQL format_type 类型，用于检测物理列类型漂移。
 * @param database 授权视图所在数据库，必须与实际连接身份一致。
 * @param dialect 服务端固定的 POSTGRESQL 方言。
 * @param queryContractVersion 受控查询契约版本，与 Agent JSON 协议版本独立。
 */
public record SqlCatalogSnapshot(String version, String ruleVersion, String schema,
        Map<String,Set<String>> tables, List<SqlRelation> relations, Map<String,Map<String,String>> types,
        String database, String dialect, String queryContractVersion) {
    public SqlCatalogSnapshot(String version, String ruleVersion, String schema, Map<String,Set<String>> tables,
            List<SqlRelation> relations, Map<String,Map<String,String>> types) {
        this(version, ruleVersion, schema, tables, relations, types, "commerce", "POSTGRESQL", "PG-SQL-1");
    }
    public SqlCatalogSnapshot {
        Map<String,Set<String>> tableCopy=new LinkedHashMap<>();
        for (Map.Entry<String,Set<String>> entry:tables.entrySet()) { tableCopy.put(entry.getKey(),java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(entry.getValue()))); }
        tables=java.util.Collections.unmodifiableMap(tableCopy); relations=List.copyOf(relations);
        Map<String,Map<String,String>> typeCopy=new LinkedHashMap<>();
        for (Map.Entry<String,Map<String,String>> entry:types.entrySet()) { typeCopy.put(entry.getKey(),java.util.Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue()))); }
        types=java.util.Collections.unmodifiableMap(typeCopy);
    }
}
