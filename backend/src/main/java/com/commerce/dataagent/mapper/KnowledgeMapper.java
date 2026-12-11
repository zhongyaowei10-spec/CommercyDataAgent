package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.entity.KnowledgeDraft;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.entity.KnowledgeRule;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface KnowledgeMapper {
    @Select("SELECT " + ENTRY_COLUMNS + " FROM knowledge_release_entries WHERE release_version=#{version}"
            + " AND knowledge_type='BUSINESS_ALIAS' AND LOCATE(LOWER(REPLACE(title,' ','')),#{question}) > 0 LIMIT 20")
    List<KnowledgeEntry> exactAliases(@Param("version") String version, @Param("question") String question);

    @Select("""
            SELECT release_version AS version,model_id AS modelId,dimensions,collection_name AS collectionName,status
            FROM knowledge_release_indexes WHERE release_version=#{version} AND model_id=#{model} AND dimensions=#{dimensions}
            """)
    KnowledgeBuildPO releaseIndex(@Param("version") String version, @Param("model") String model, @Param("dimensions") int dimensions);

    @Insert("""
            INSERT INTO knowledge_release_indexes(release_version,model_id,dimensions,collection_name,status)
            VALUES(#{version},#{modelId},#{dimensions},#{collectionName},'INDEXED')
            ON DUPLICATE KEY UPDATE collection_name=VALUES(collection_name),status='INDEXED'
            """)
    void indexReady(KnowledgeBuildPO index);
    String DRAFT = "SELECT id, owner_id AS ownerId, source_version AS sourceVersion, revision, created_at AS createdAt FROM knowledge_drafts ";
    String RULE_COLUMNS = """
            metric_id AS metricId, label, event_type AS eventType, time_field AS timeField,
            value_field AS valueField, aggregation, operation, left_metric AS leftMetric,
            right_metric AS rightMetric, dataset, dimensions, sku_filter AS skuFilter, category_filter AS categoryFilter
            """;
    String RULE_NAMES = """
            metric_id,label,event_type,time_field,value_field,aggregation,operation,left_metric,right_metric,
            dataset,dimensions,sku_filter,category_filter
            """;
    String ENTRY_COLUMNS = """
            entry_id AS entryId, knowledge_type AS knowledgeType, title, body, target_id AS targetId,
            expected_intent AS expectedIntent
            """;
    String BUILD = """
            SELECT b.release_version AS version, b.draft_id AS draftId, b.draft_revision AS draftRevision,
                   a.username AS requestedBy, b.status, b.model_id AS modelId, b.dimensions,
                   b.collection_name AS collectionName, b.attempts, b.indexed_count AS indexedCount,
                   b.error, b.created_at AS createdAt, b.completed_at AS completedAt,
                   b.activated_at AS activatedAt, ab.username AS activatedBy, b.activation_error AS activationError
            FROM knowledge_builds b JOIN accounts a ON a.id=b.requested_by
            LEFT JOIN accounts ab ON ab.id=b.activated_by
            """;

    @Select("SELECT id FROM accounts WHERE username=#{username} AND account_role='ADMIN'")
    Long adminId(@Param("username") String username);

    @Insert("INSERT INTO knowledge_drafts(owner_id,source_version) VALUES(#{ownerId},#{sourceVersion})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void createDraft(KnowledgeDraft draft);

    @Select(DRAFT + " WHERE id=#{id}")
    KnowledgeDraft draft(@Param("id") long id);

    @Select(DRAFT + " WHERE id=#{id} FOR UPDATE")
    KnowledgeDraft lockDraft(@Param("id") long id);

    @Select(DRAFT + " WHERE owner_id=#{ownerId} ORDER BY id DESC LIMIT 100")
    List<KnowledgeDraft> drafts(@Param("ownerId") long ownerId);

    @Update("UPDATE knowledge_drafts SET revision=revision+1 WHERE id=#{id} AND revision=#{revision}")
    int revise(@Param("id") long id, @Param("revision") long revision);

    @Insert("INSERT INTO knowledge_draft_rules(draft_id," + RULE_NAMES + ") SELECT #{id}," + RULE_NAMES
            + " FROM analytics_rules WHERE release_version=#{version}")
    void copyRules(@Param("id") long id, @Param("version") String version);

    @Insert("""
            INSERT INTO knowledge_draft_entries(draft_id,entry_id,knowledge_type,title,body,target_id,expected_intent)
            SELECT #{id},entry_id,knowledge_type,title,body,target_id,expected_intent
            FROM knowledge_release_entries WHERE release_version=#{version}
            """)
    void copyEntries(@Param("id") long id, @Param("version") String version);

    @Select("SELECT " + RULE_COLUMNS + " FROM knowledge_draft_rules WHERE draft_id=#{id} ORDER BY metric_id")
    List<KnowledgeRule> draftRules(@Param("id") long id);

    @Select("SELECT " + ENTRY_COLUMNS + ", enabled FROM knowledge_draft_entries WHERE draft_id=#{id} ORDER BY entry_id")
    List<KnowledgeEntry> draftEntries(@Param("id") long id);

    @Insert("""
            INSERT INTO knowledge_draft_entries(draft_id,entry_id,knowledge_type,title,body,target_id,expected_intent,enabled)
            VALUES(#{id},#{entry.entryId},#{entry.knowledgeType},#{entry.title},#{entry.body},#{entry.targetId},
                   #{entry.expectedIntent},#{entry.enabled})
            ON DUPLICATE KEY UPDATE knowledge_type=VALUES(knowledge_type), title=VALUES(title), body=VALUES(body),
                target_id=VALUES(target_id), expected_intent=VALUES(expected_intent), enabled=VALUES(enabled)
            """)
    void saveEntry(@Param("id") long id, @Param("entry") KnowledgeEntry entry);

    @Insert("INSERT INTO knowledge_draft_rules(draft_id," + RULE_NAMES + ") VALUES(#{id},"
            + """
            #{rule.metricId},#{rule.label},#{rule.eventType},#{rule.timeField},#{rule.valueField},#{rule.aggregation},
            #{rule.operation},#{rule.leftMetric},#{rule.rightMetric},#{rule.dataset},#{rule.dimensions},
            #{rule.skuFilter},#{rule.categoryFilter})
            ON DUPLICATE KEY UPDATE label=VALUES(label), event_type=VALUES(event_type), time_field=VALUES(time_field),
                value_field=VALUES(value_field), aggregation=VALUES(aggregation), operation=VALUES(operation),
                left_metric=VALUES(left_metric), right_metric=VALUES(right_metric), dataset=VALUES(dataset),
                dimensions=VALUES(dimensions), sku_filter=VALUES(sku_filter), category_filter=VALUES(category_filter)
            """)
    void saveRule(@Param("id") long id, @Param("rule") KnowledgeRule rule);

    @Insert("INSERT INTO analytics_releases(version) VALUES(#{version})")
    void createRelease(@Param("version") String version);

    @Insert("INSERT INTO analytics_rules(release_version," + RULE_NAMES + ") SELECT #{version}," + RULE_NAMES
            + " FROM knowledge_draft_rules WHERE draft_id=#{id}")
    void freezeRules(@Param("id") long id, @Param("version") String version);

    @Insert("""
            INSERT INTO knowledge_release_entries(release_version,entry_id,knowledge_type,title,body,target_id,expected_intent)
            SELECT #{version},entry_id,knowledge_type,title,body,target_id,expected_intent
            FROM knowledge_draft_entries WHERE draft_id=#{id} AND enabled=TRUE
            """)
    void freezeEntries(@Param("id") long id, @Param("version") String version);

    @Select("SELECT " + ENTRY_COLUMNS + ", TRUE AS enabled FROM knowledge_release_entries WHERE release_version=#{version} ORDER BY entry_id")
    List<KnowledgeEntry> releaseEntries(@Param("version") String version);

    @Insert("""
            INSERT INTO knowledge_builds(release_version,draft_id,draft_revision,requested_by,status,model_id,dimensions,collection_name)
            VALUES(#{build.version},#{build.draftId},#{build.draftRevision},#{requestedBy},'QUEUED',
                   #{build.modelId},#{build.dimensions},#{build.collectionName})
            """)
    void createBuild(@Param("build") KnowledgeBuildPO build, @Param("requestedBy") long requestedBy);

    @Select(BUILD + " WHERE b.release_version=#{version}")
    KnowledgeBuildPO build(@Param("version") String version);

    @Select(BUILD + " WHERE b.draft_id=#{id} AND b.draft_revision=#{revision}")
    KnowledgeBuildPO buildForRevision(@Param("id") long id, @Param("revision") long revision);

    @Select(BUILD + " ORDER BY b.created_at DESC LIMIT 100")
    List<KnowledgeBuildPO> builds();

    @Select("""
            SELECT release_version FROM knowledge_builds
            WHERE status='QUEUED' OR (status='BUILDING' AND lease_until < CURRENT_TIMESTAMP(6))
            ORDER BY created_at LIMIT 1
            """)
    String nextBuild();

    @Update("""
            UPDATE knowledge_builds SET status='BUILDING', attempts=attempts+1, worker_token=#{token},
                lease_until=DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL 10 MINUTE), error=NULL, completed_at=NULL
            WHERE release_version=#{version}
                AND (status='QUEUED' OR (status='BUILDING' AND lease_until < CURRENT_TIMESTAMP(6)))
            """)
    int claim(@Param("version") String version, @Param("token") String token);

    @Update("""
            UPDATE knowledge_builds SET status=#{status}, indexed_count=#{count}, error=#{error},
                completed_at=CURRENT_TIMESTAMP(6), lease_until=NULL
            WHERE release_version=#{version} AND worker_token=#{token} AND status='BUILDING'
            """)
    int finish(@Param("version") String version, @Param("token") String token, @Param("status") String status,
               @Param("count") int count, @Param("error") String error);

    @Update("""
            UPDATE knowledge_builds SET status='QUEUED', error=NULL, completed_at=NULL
            WHERE release_version=#{version} AND status='FAILED'
            """)
    int retry(@Param("version") String version);

    @Update("UPDATE knowledge_builds SET activation_error=#{error} WHERE release_version=#{version}")
    int activationFailed(@Param("version") String version, @Param("error") String error);

    @Update("""
            UPDATE knowledge_builds SET activated_at=CURRENT_TIMESTAMP(6), activated_by=#{adminId}, activation_error=NULL
            WHERE release_version=#{version}
            """)
    int markActivated(@Param("version") String version, @Param("adminId") long adminId);
}
