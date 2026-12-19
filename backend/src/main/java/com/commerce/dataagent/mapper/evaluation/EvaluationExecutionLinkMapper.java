package com.commerce.dataagent.mapper.evaluation;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface EvaluationExecutionLinkMapper {
    @Update("UPDATE evaluation_execution_links SET turn_id=#{turn} WHERE attempt_id=#{id}")
    int turn(@Param("id") long id,@Param("turn") long turn);

    @Insert("INSERT INTO evaluation_execution_links(run_id,sample_id,attempt_id,baseline_id,agent_run_id,conversation_id,turn_id) VALUES(#{run},#{sample},#{attempt},#{baseline},#{agent},#{conversation},#{turn})")
    int insert(@Param("run") long run,@Param("sample") long sample,@Param("attempt") long attempt,
               @Param("baseline") String baseline,@Param("agent") String agent,
               @Param("conversation") Long conversation,@Param("turn") Long turn);

    @Select("SELECT run_id,sample_id,attempt_id,baseline_id,agent_run_id,conversation_id,turn_id FROM evaluation_execution_links WHERE attempt_id=#{id}")
    Map<String,Object> find(@Param("id") long id);
}
