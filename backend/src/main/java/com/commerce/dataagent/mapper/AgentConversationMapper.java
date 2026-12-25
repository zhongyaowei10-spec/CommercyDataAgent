package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.entity.AgentConversation;
import com.commerce.dataagent.domain.entity.AgentTurn;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AgentConversationMapper {
    String CONVERSATION = """
            SELECT id,mode,owner_id AS ownerId,initial_json AS initialJson,confirmed_json AS confirmedJson,
                draft_json AS draftJson,pending_json AS pendingJson,run_token AS runToken,created_at AS createdAt
            FROM agent_conversations
            """;
    String TURN = """
            SELECT id,conversation_id AS conversationId,run_id AS runId,retry_of AS retryOf,question,
                release_version AS releaseVersion,status,duration_ms AS durationMs,
                snapshot_json AS snapshotJson,trace_id AS traceId,created_at AS createdAt FROM agent_turns
            """;

    @Select("SELECT id FROM accounts WHERE username=#{name} AND account_role IN ('OPERATOR','ADMIN')")
    Long ownerId(@Param("name") String name);

    @Insert("""
            INSERT INTO agent_conversations(owner_id,initial_json,confirmed_json,pending_json,mode)
            VALUES(#{ownerId},CAST(#{initialJson,jdbcType=VARCHAR} AS jsonb),CAST(#{confirmedJson,jdbcType=VARCHAR} AS jsonb),'[]',#{mode})
            """)
    @Options(useGeneratedKeys=true, keyProperty="id")
    void create(AgentConversation conversation);

    @Select(CONVERSATION + " WHERE id=#{id} AND owner_id=#{owner}")
    AgentConversation owned(@Param("id") long id, @Param("owner") long owner);

    @Select(CONVERSATION + " WHERE id=#{id} AND owner_id=#{owner} FOR UPDATE")
    AgentConversation lockOwned(@Param("id") long id, @Param("owner") long owner);

    @Select(CONVERSATION + " WHERE owner_id=#{owner} ORDER BY id DESC LIMIT 100")
    List<AgentConversation> list(@Param("owner") long owner);

    @Update("""
            UPDATE agent_conversations SET run_token=#{token},lease_until=CURRENT_TIMESTAMP(6) + INTERVAL '5 minutes'
            WHERE id=#{id} AND owner_id=#{owner} AND (run_token IS NULL OR lease_until < CURRENT_TIMESTAMP(6))
            """)
    int claim(@Param("id") long id, @Param("owner") long owner, @Param("token") String token);

    @Update("""
            UPDATE agent_conversations SET confirmed_json=CAST(#{confirmed,jdbcType=VARCHAR} AS jsonb),draft_json=CAST(#{draft,jdbcType=VARCHAR} AS jsonb),pending_json=CAST(#{pending,jdbcType=VARCHAR} AS jsonb),
                run_token=NULL,lease_until=NULL WHERE id=#{id} AND run_token=#{token}
            """)
    int complete(@Param("id") long id, @Param("token") String token, @Param("confirmed") String confirmed,
                 @Param("draft") String draft, @Param("pending") String pending);

    @Update("UPDATE agent_conversations SET run_token=NULL,lease_until=NULL WHERE id=#{id} AND run_token=#{token}")
    int release(@Param("id") long id, @Param("token") String token);

    @Insert("""
            INSERT INTO agent_turns(conversation_id,run_id,retry_of,question,release_version,status,duration_ms,snapshot_json,trace_id)
            VALUES(#{conversationId},#{runId},#{retryOf},#{question},#{releaseVersion},#{status},#{durationMs},CAST(#{snapshotJson,jdbcType=VARCHAR} AS jsonb),#{traceId})
            """)
    @Options(useGeneratedKeys=true, keyProperty="id")
    void insertTurn(AgentTurn turn);

    @Select(TURN + " WHERE conversation_id=#{id} ORDER BY id DESC LIMIT 100")
    List<AgentTurn> turns(@Param("id") long id);

    @Select(TURN + " WHERE conversation_id=#{id} ORDER BY id DESC LIMIT 3")
    List<AgentTurn> recentTurns(long id);

    @Select(TURN + " WHERE id=#{turnId} AND conversation_id=#{id}")
    AgentTurn turn(@Param("id") long id, @Param("turnId") long turnId);

    @Select(TURN + " WHERE retry_of=#{turnId} AND conversation_id=#{id}")
    AgentTurn retried(@Param("id") long id, @Param("turnId") long turnId);
}
