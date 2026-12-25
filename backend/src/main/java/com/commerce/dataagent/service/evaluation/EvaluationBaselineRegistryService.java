package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.integration.evaluation.*;
import com.commerce.dataagent.integration.chat.*;
import com.commerce.dataagent.integration.vector.*;
import com.commerce.dataagent.mapper.evaluation.*;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** 显式登记隔离基线，数据变化不能通过重启或重复登记覆盖。 */
@Service
public class EvaluationBaselineRegistryService {
    private final EvaluationRegistryProperties properties;
    private final EvaluationScoringProperties scoring;
    private final EvaluationBaselineBindingMapper bindings;
    private final EvaluationVectorFactory vectorFactory;
    private final ChatAgentModel chat;
    private final SqlIntentModel model;
    private final Clock clock;
    private final String modelId;
    private final List<org.apache.ibatis.plugin.Interceptor> plugins;
    private final Map<String,EvaluationRuntimeService> runtimes = new HashMap<>();
    private final JsonMapper json = JsonMapper.builder().build();

    public EvaluationBaselineRegistryService(EvaluationRegistryProperties properties,
            EvaluationScoringProperties scoring, EvaluationBaselineBindingMapper bindings,
            EvaluationVectorFactory vectorFactory, ChatAgentModel chat, SqlIntentModel model,
            Clock clock, @Value("${commerce.chat.model:unconfigured}") String modelId,
            List<org.apache.ibatis.plugin.Interceptor> plugins) {
        this.properties=properties;this.scoring=scoring;this.bindings=bindings;this.vectorFactory=vectorFactory;
        this.chat=chat;this.model=model;this.clock=clock;this.modelId=modelId;this.plugins=plugins;
    }

    public Map<String,String> register(String alias, String expectedHash) {
        String owner = KnowledgePermissions.requireAdmin();
        EvaluationRegistryProperties.Baseline settings = settings(alias);
        if (!Objects.equals(settings.getManifestHash(),expectedHash)) { throw new IllegalArgumentException("基线摘要不符。"); }
        EvaluationRuntimeService runtime = runtime(alias);
        validateSource(runtime,settings,runtime.analytics.activeVersion());
        String observed = fingerprint(runtime,catalog(runtime,settings));
        String source = sourceHash(settings);
        Map<String,Object> existing = bindings.find(alias);
        if (existing == null) {
            try { bindings.register(alias,expectedHash,observed,source,owner); }
            catch (org.springframework.dao.DuplicateKeyException raced) { /* 仅核对并发登记，不覆盖快照。 */ }
            existing = bindings.find(alias);
        }
        if (existing == null || !expectedHash.equals(existing.get("manifest_hash"))
                || !observed.equals(existing.get("data_hash")) || !source.equals(existing.get("source_hash"))) {
            throw new IllegalStateException("基线已登记为另一快照，须使用新标识。");
        }
        return Map.of("baselineId",alias,"baselineHash",expectedHash,"dataHash",observed);
    }

    public Map<String,String> prepareIndexes(String alias,String rule) {
        KnowledgePermissions.requireAdmin();
        EvaluationRegistryProperties.Baseline settings = settings(alias);
        EvaluationRuntimeService runtime = runtime(alias);
        validateSource(runtime,settings,rule);
        SqlCatalogSnapshot catalog = runtime.catalogs.snapshot(rule);
        runtime.catalogs.verifyPhysical(catalog);
        if (runtime.analytics.rules(rule).isEmpty()) { throw new IllegalStateException("候选规则快照不存在。"); }
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion(rule);build.setModelId(runtime.vectors.modelId());build.setDimensions(runtime.vectors.dimensions());
        build.setSpaceId(runtime.vectors.spaceId());build.setStatus("INDEXED");
        runtime.vectors.build(build,runtime.knowledgeMapper.releaseEntries(rule));
        runtime.knowledgeMapper.indexReady(build);
        runtime.indexes.prepare(rule);
        return Map.of("ruleVersion",rule,"knowledgeSpaceId",runtime.vectors.spaceId(),
                "schemaSpaceId",runtime.schemaVectors.spaceId());
    }

    public EvaluationRunContext freeze(String alias, String expectedHash, long versionId, String datasetHash,
            String rule, Instant asOf, int k, String mode) {
        KnowledgePermissions.requireAdmin();
        return freezeInternal(alias, expectedHash, versionId, datasetHash, rule, asOf, k, mode);
    }

    /** 供已通过身份校验的后台任务与 verify 复用，不再次读取线程会话。 */
    EvaluationRunContext freezeInternal(String alias, String expectedHash, long versionId, String datasetHash,
            String rule, Instant asOf, int k, String mode) {
        EvaluationRegistryProperties.Baseline settings = settings(alias);
        EvaluationRuntimeService runtime = runtime(alias);
        validateSource(runtime,settings,rule);
        Map<String,Object> binding = bindings.find(alias);
        if (binding == null || !Objects.equals(expectedHash,binding.get("manifest_hash"))
                || !sourceHash(settings).equals(binding.get("source_hash"))) {
            throw new IllegalStateException("基线未登记或身份不符。");
        }
        SqlCatalogSnapshot catalog = runtime.catalogs.snapshot(rule);
        runtime.catalogs.verifyPhysical(catalog);
        if (!settings.getSchemaVersion().equals(catalog.version())
                || !catalog.database().equals(runtime.query.mapper(EvaluationBaselineFactsMapper.class).database())
                || !catalog.schema().equals(settings.getQuerySchema())
                || !runtime.indexes.ready(catalog) || runtime.analytics.rules(rule).isEmpty()) {
            throw new IllegalStateException("候选规则、目录或索引未就绪。");
        }
        KnowledgeVectorIndex vectors = runtime.vectors;
        SqlSchemaVectorIndex schemaVectors = runtime.schemaVectors;
        KnowledgeBuildPO build = runtime.knowledgeMapper.releaseIndex(rule,vectors.modelId(),vectors.dimensions(),vectors.spaceId());
        if (build == null) { build = runtime.knowledgeMapper.build(rule); }
        if (build == null || !"INDEXED".equals(build.getStatus()) || !rule.equals(build.getVersion())
                || !vectors.modelId().equals(build.getModelId()) || vectors.dimensions()!=build.getDimensions()
                || !vectors.spaceId().equals(build.getSpaceId())) {
            throw new IllegalStateException("候选知识索引未就绪。");
        }
        String dataHash = fingerprint(runtime,catalog);
        if (!dataHash.equals(binding.get("data_hash"))) { throw new IllegalStateException("基线事实已变化。"); }
        if (asOf == null || modelId.isBlank() || "unconfigured".equals(modelId)) {
            throw new IllegalArgumentException("评测时刻或模型未配置。");
        }
        EvaluationRunContext context = new EvaluationRunContext();
        context.setBaselineId(alias);context.setBaselineHash(expectedHash);context.setDataHash(dataHash);
        context.setDatabaseEngine("POSTGRESQL");context.setDialect("POSTGRESQL");
        context.setDatabaseVersion(runtime.query.mapper(EvaluationBaselineFactsMapper.class).engineVersion());
        context.setDatabase(catalog.database());context.setFactsSchema(settings.getFactsSchema());context.setQuerySchema(settings.getQuerySchema());
        context.setSeedVersion(settings.getSeedVersion());context.setQueryContractVersion(catalog.queryContractVersion());
        context.setKnowledgeSpace(vectors.space());context.setSchemaSpace(schemaVectors.space());
        context.setDatasetVersionId(versionId);context.setDatasetHash(datasetHash);
        context.setRuleVersion(rule);context.setSchemaVersion(catalog.version());context.setKnowledgeIndexVersion(build.getVersion());
        context.setEmbeddingId(vectors.modelId());context.setEmbeddingDimensions(vectors.dimensions());
        context.setKnowledgeSpaceId(vectors.spaceId());context.setSchemaSpaceId(schemaVectors.spaceId());
        context.setModelId(modelId);context.setPromptVersion("CHAT-SQL-PG-PROMPT-3");context.setAsOf(asOf);context.setTimeZone("Asia/Shanghai");context.setTopK(k);context.setMode(mode);
        context.setJudgeConfigId(scoring.getJudgeConfigId());context.setJudgeConfigHash(scoring.judgeConfigHash());
        context.setJudgeEngineVersion(scoring.getJudgeEngineVersion());context.setJudgePromptVersion(scoring.getJudgePromptVersion());
        context.setJudgeModel(scoring.getJudgeModel());
        new com.commerce.dataagent.domain.rule.evaluation.EvaluationRunRules().validate(context);
        return context;
    }

    public void verify(EvaluationRunContext context) {
        EvaluationRunContext current = freezeInternal(context.getBaselineId(),context.getBaselineHash(),context.getDatasetVersionId(),
                context.getDatasetHash(),context.getRuleVersion(),context.getAsOf(),context.getTopK(),context.getMode());
        if (!json.valueToTree(current).equals(json.valueToTree(configurationOnly(context)))) {
            throw new IllegalStateException("冻结的模型、规则或索引身份已变化。");
        }
    }

    public EvaluationRunContext configurationOnly(EvaluationRunContext context) {
        EvaluationRunContext copy = json.readValue(json.writeValueAsString(context),EvaluationRunContext.class);
        copy.setRetrievals(new ArrayList<>()); return copy;
    }

    synchronized EvaluationRuntimeService runtime(String alias) {
        EvaluationRegistryProperties.Baseline settings = settings(alias);
        return runtimes.computeIfAbsent(alias,key -> {
            String namespace = hash(alias+"|"+sourceHash(settings)).substring(0,24);
            return new EvaluationRuntimeService(settings,vectorFactory.knowledge(namespace),
                    vectorFactory.schema(namespace),chat,model,clock,modelId,plugins);
        });
    }

    private EvaluationRegistryProperties.Baseline settings(String alias) {
        if (alias == null || !alias.matches("[a-zA-Z0-9][a-zA-Z0-9_./-]{0,99}") || !properties.getBaselines().containsKey(alias)) {
            throw new IllegalArgumentException("基线未在服务端配置。");
        }
        EvaluationRegistryProperties.Baseline settings = properties.getBaselines().get(alias);
        if (settings.getManifestHash() == null || !settings.getManifestHash().matches("[a-f0-9]{64}")
                || settings.getSchemaVersion() == null) { throw new IllegalArgumentException("基线配置不完整。"); }
        return settings;
    }

    private void validateSource(EvaluationRuntimeService runtime, EvaluationRegistryProperties.Baseline settings,String rule) {
        EvaluationBaselineFactsMapper facts = runtime.metadata.mapper(EvaluationBaselineFactsMapper.class);
        String database = facts.database();
        EvaluationBaselineFactsMapper reader = runtime.query.mapper(EvaluationBaselineFactsMapper.class);
        EvaluationBaselineFactsMapper reference = runtime.reference.mapper(EvaluationBaselineFactsMapper.class);
        String querySchema = settings.getQuerySchema();
        if (database == null || !database.equals(settings.getDatabase()) || database.equals(bindings.database())
                || !database.equals(reader.database()) || !database.equals(reference.database())
                || !facts.serverUuid().equals(reader.serverUuid()) || !facts.serverUuid().equals(reference.serverUuid())
                || !"evaluation_facts".equals(settings.getFactsSchema()) || !"evaluation_query".equals(querySchema)
                || settings.getQueryUsername().equals(settings.getReferenceUsername()) || facts.factsWritable()) {
            throw new IllegalStateException("PG基线身份、事实封存或隔离范围不符。");
        }
        for (EvaluationSessionProvider provider : List.of(runtime.query,runtime.reference)) {
            com.commerce.dataagent.mapper.query.ReadOnlyQueryMapper access=provider.mapper(com.commerce.dataagent.mapper.query.ReadOnlyQueryMapper.class);
            Map<String,Object> identity=access.identity();
            if(!Objects.equals(identity.get("username"),provider==runtime.query?settings.getQueryUsername():settings.getReferenceUsername())
                    || !Boolean.FALSE.equals(identity.get("privileged")) || access.unsafePrivileges(querySchema)) {
                throw new IllegalStateException("评测只读角色权限不符合要求。");
            }
        }
        Map<String,String> definitions = new HashMap<>();
        for (Map<String,Object> view : facts.views(querySchema)) {
            definitions.put(String.valueOf(view.get("name")),view.get("sources")==null?null:"SELECT 1 FROM "+view.get("sources"));
        }
        // 授权目录不能仅凭视图名称通过；逐个核对真实视图的事实来源。
        for (String table : runtime.catalogs.snapshot(rule).tables().keySet()) {
            new com.commerce.dataagent.domain.rule.evaluation.EvaluationViewBindingRules().validate(definitions.get(table),settings.getFactsSchema());
        }
        tools.jackson.databind.JsonNode descriptor = json.readTree(facts.manifest());
        if (!settings.getManifestHash().equals(descriptor.path("sha256").asText())
                || !settings.getSeedVersion().equals(descriptor.path("seedVersion").asText())
                || !"POSTGRESQL".equals(descriptor.path("dialect").asText())) {
            throw new IllegalStateException("基线清单摘要不符。");
        }
    }

    private SqlCatalogSnapshot catalog(EvaluationRuntimeService runtime, EvaluationRegistryProperties.Baseline settings) {
        SqlCatalogSnapshot catalog = runtime.catalogs.snapshot(runtime.analytics.activeVersion());
        if (!settings.getSchemaVersion().equals(catalog.version())) { throw new IllegalStateException("基线目录不符。"); }
        runtime.catalogs.verifyPhysical(catalog); return catalog;
    }

    private String sourceHash(EvaluationRegistryProperties.Baseline settings) {
        return hash(settings.getMetadataUrl()+"|"+settings.getMetadataUsername()+"|"+settings.getQueryUrl()+"|"
                +settings.getQueryUsername()+"|"+settings.getManifestHash()+"|"+settings.getSchemaVersion()+"|"
                +settings.getDatabase()+"|"+settings.getFactsSchema()+"|"+settings.getQuerySchema()+"|"+settings.getSeedVersion()+"|"+settings.getReferenceUrl()+"|"+settings.getReferenceUsername());
    }

    private String fingerprint(EvaluationRuntimeService runtime, SqlCatalogSnapshot catalog) {
        return runtime.query.readTransaction(() -> {
            List<String> result = new ArrayList<>();
            long bytes=0;
            for (Map.Entry<String,Set<String>> table : new TreeMap<>(catalog.tables()).entrySet()) {
                List<String> columns = new ArrayList<>(table.getValue());Collections.sort(columns);
                List<Map<String,Object>> rows = runtime.query.mapper(EvaluationBaselineFactsMapper.class).facts(table.getKey(),columns);
                if (rows.size()>100000) { throw new IllegalStateException("基线超过首版指纹上限。"); }
                List<String> normalized = new ArrayList<>();
                for (Map<String,Object> row : rows) {
                    List<String> values = new ArrayList<>();
                    for (String column : columns) {
                        Object cell = row.get(column);
                        values.add(canonicalCell(cell));
                    }
                    String encoded = json.writeValueAsString(values); bytes += encoded.getBytes(StandardCharsets.UTF_8).length;
                    if (bytes>67108864) { throw new IllegalStateException("基线超过首版大小上限。"); }
                    normalized.add(encoded);
                }
                Collections.sort(normalized);
                result.add(table.getKey()+json.writeValueAsString(columns)+json.writeValueAsString(normalized));
            }
            return hash(json.writeValueAsString(result));
        });
    }

    private String canonicalCell(Object value) {
        if (value == null) { return null; }
        if (value instanceof BigDecimal number) { return number.stripTrailingZeros().toPlainString(); }
        // 时间指纹固定为 UTC，避免 JVM 默认时区影响相同数据库的登记结果。
        if (value instanceof java.sql.Timestamp time) { return time.toInstant().toString(); }
        if (value instanceof java.sql.Date date) { return date.toLocalDate().toString(); }
        if (value instanceof java.sql.Time time) { return time.toLocalTime().toString(); }
        if (value instanceof java.time.OffsetDateTime time) { return time.toInstant().toString(); }
        if (value instanceof org.postgresql.util.PGobject pg && ("jsonb".equals(pg.getType()) || "json".equals(pg.getType()))) {
            return new com.commerce.dataagent.domain.rule.evaluation.EvaluationContentHash().canonicalJson(pg.getValue());
        }
        if (value instanceof byte[] bytes) { return Base64.getEncoder().encodeToString(bytes); }
        return String.valueOf(value);
    }

    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException unavailable) { throw new IllegalStateException(unavailable); }
    }

    @jakarta.annotation.PreDestroy public synchronized void close() {
        for (EvaluationRuntimeService runtime : runtimes.values()) { runtime.close(); }
        runtimes.clear();
    }
}
